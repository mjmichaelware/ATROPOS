"""Who answers the questions. Any model fits; none is built in, and none is pretended.

A seat takes an address that speaks the common chat format (a program on this
machine such as Ollama, or a provider) or a command that takes a prompt. With
nobody in the reader's seat a reading does not start, and says so. With nobody
in the witness's seat the reader's model is asked a second time, blind, and the
result says that the second judge was the same model.

    SPECGRAPH_READER_URL     address up to and including /v1
    SPECGRAPH_READER_MODEL   the model's name there
    SPECGRAPH_READER_KEY     only when the address wants one
    SPECGRAPH_READER_COMMAND instead of the three above; {prompt} marks where the prompt goes, else standard input
    SPECGRAPH_WITNESS_...    the same four, for the second judge
"""

from __future__ import annotations

import json
import os
import shlex
import subprocess
import tempfile
import time
import urllib.error
import urllib.request
from collections.abc import Callable, Mapping
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass, field
from threading import Event
from typing import Protocol, TypeVar

from ..errors import ReaderUnavailable
from .passages import compact
from .pipeline import Reading, read_text
from .questions import READER, WITNESS, Answers, Needs, Question

T = TypeVar("T")

TRIES = 3
LONGEST_WAIT = 60


class NoModel(ReaderUnavailable):
    """Nobody sits in the reader's seat."""


class NoAnswer(ReaderUnavailable):
    """Somebody was asked and did not answer. What was answered before is kept."""


class ReadingIncomplete(ReaderUnavailable):
    """Part of a text got no usable answer. A plan made from the rest would look whole and not be."""

    def __init__(self, reading: Reading):
        self.reading = reading
        missing = []
        if reading.unread:
            missing.append("nobody accounted for lines " + compact(set(reading.unread)))
        if reading.unjudged:
            missing.append(f"{len(reading.unjudged)} findings were never judged")
        if reading.unlinked:
            missing.append(f"nobody said how {'; '.join(reading.unlinked)} bear on each other")
        super().__init__("the text was not read to the end: " + "; ".join(missing) + ". Running it again asks again.")


class Model(Protocol):
    name: str

    def ask(self, prompt: str) -> str: ...


@dataclass(frozen=True, slots=True)
class HttpModel:
    """A model behind an address that speaks the common chat format."""

    url: str
    name: str
    key: str = field(default="", repr=False)
    seconds: int = 900

    def ask(self, prompt: str) -> str:
        body = {"model": self.name, "messages": [{"role": "user", "content": prompt}], "temperature": 0, "stream": False}
        request = urllib.request.Request(
            self.url.rstrip("/") + "/chat/completions", json.dumps(body).encode("utf-8"),
            {"Content-Type": "application/json", **({"Authorization": f"Bearer {self.key}"} if self.key else {})},
        )
        for attempt in range(1, TRIES + 1):
            try:
                with urllib.request.urlopen(request, timeout=self.seconds) as response:
                    return self._text(json.loads(response.read().decode("utf-8")))
            except urllib.error.HTTPError as error:
                busy = error.code in (408, 429, 500, 502, 503, 504)
                if not busy or attempt == TRIES:
                    raise NoAnswer(f"{self.name} refused with status {error.code}") from error
                pause = error.headers.get("Retry-After", "")
                wait = int(pause) if pause.isdigit() else 2 ** attempt
                if wait > LONGEST_WAIT:
                    raise NoAnswer(f"{self.name} asks to wait {wait} seconds") from error
                time.sleep(wait)
            except (OSError, ValueError) as error:
                raise NoAnswer(f"{self.name} could not be reached: {type(error).__name__}") from error
        raise NoAnswer(f"{self.name} did not answer")

    def _text(self, reply: object) -> str:
        try:
            choice = reply["choices"][0]  # type: ignore[index]
            text = str(choice["message"]["content"] or "")
        except (KeyError, IndexError, TypeError) as error:
            raise NoAnswer(f"{self.name} replied in a form nobody can read") from error
        if choice.get("finish_reason") == "length":
            text = text.rpartition("\n")[0]  # cut off mid-line: the last line is not what it meant to say
        if not text.strip():
            raise NoAnswer(f"{self.name} answered nothing")
        return text


@dataclass(frozen=True, slots=True)
class CommandModel:
    """A command-line model. It runs in an empty folder: the prompt is all it gets."""

    command: tuple[str, ...]
    seconds: int = 1200

    @property
    def name(self) -> str:
        return " ".join(part for part in self.command if part != "{prompt}")

    def ask(self, prompt: str) -> str:
        placed = "{prompt}" in self.command
        words = [prompt if part == "{prompt}" else part for part in self.command]
        # Files, not pipes: a helper the command leaves behind would hold a pipe open for ever.
        with tempfile.TemporaryDirectory() as empty, tempfile.TemporaryFile() as out, tempfile.TemporaryFile() as inp:
            inp.write(b"" if placed else prompt.encode("utf-8"))
            inp.seek(0)
            try:
                done = subprocess.run(words, cwd=empty, stdin=inp, stdout=out, stderr=subprocess.DEVNULL,
                                      timeout=self.seconds, check=False)
            except (OSError, subprocess.TimeoutExpired) as error:
                raise NoAnswer(f"{self.command[0]} gave no answer: {type(error).__name__}") from error
            out.seek(0)
            text = out.read().decode("utf-8", "replace")
        if done.returncode or not text.strip():
            raise NoAnswer(f"{self.command[0]} gave no answer (exit {done.returncode})")
        return text


def model_from(environment: Mapping[str, str], seat: str) -> Model | None:
    def value(name: str) -> str:
        return environment.get(f"SPECGRAPH_{seat.upper()}_{name}", "").strip()

    if value("COMMAND"):
        return CommandModel(tuple(shlex.split(value("COMMAND"))))
    if not value("URL") and not value("MODEL"):
        return None
    if not value("URL").startswith(("http://", "https://")) or not value("MODEL"):
        raise NoModel(f"the {seat} needs both SPECGRAPH_{seat.upper()}_URL (http or https) and SPECGRAPH_{seat.upper()}_MODEL")
    return HttpModel(value("URL"), value("MODEL"), value("KEY"))


@dataclass(frozen=True, slots=True)
class Seats:
    """The reader and the witness."""

    reader: Model | None = None
    witness: Model | None = None
    at_once: int = 1

    @classmethod
    def from_environment(cls, environment: Mapping[str, str] = os.environ) -> Seats:
        at_once = environment.get("SPECGRAPH_READER_AT_ONCE", "1")
        return cls(model_from(environment, READER), model_from(environment, WITNESS),
                   max(1, int(at_once)) if at_once.isdigit() else 1)

    def read(self, text: str, answers: Answers, told: Callable[[int], None] = lambda _: None) -> Reading:
        """The whole text or an error; never part of it as if it were the whole."""
        reading = self.finish(lambda: read_text(text, answers), answers, told)
        if not reading.complete:
            answers.forget(reading.spent)
            raise ReadingIncomplete(reading)
        return reading

    def finish(self, step: Callable[[], T], answers: Answers, told: Callable[[int], None] = lambda _: None) -> T:
        """Repeat a step, answering what it needs, until it needs nothing. `told` hears how many questions are left."""
        while True:
            try:
                return step()
            except Needs as needs:
                left = len(needs.questions)
                told(left)
                stopped = Event()
                with ThreadPoolExecutor(self.at_once) as pool:
                    for _ in pool.map(lambda question: self._answer(question, answers, stopped), needs.questions):
                        left -= 1
                        told(left)

    def _answer(self, question: Question, answers: Answers, stopped: Event) -> None:
        """Ask whoever sits there. Once somebody stops answering, the questions still waiting are not put to them."""
        if stopped.is_set():
            return
        model = (self.witness if question.seat == WITNESS else None) or self.reader
        if model is None:
            raise NoModel(
                "nobody is set up to read: give SPECGRAPH_READER_URL and SPECGRAPH_READER_MODEL, "
                "or SPECGRAPH_READER_COMMAND. Nothing was guessed."
            )
        try:
            answers.put(question, model.ask(question.prompt), model.name)
        except BaseException:
            stopped.set()
            raise

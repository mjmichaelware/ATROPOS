"""Questions for a model, and the answers already given.

An answer is locked to the exact question it was given for. The same document
read again asks the same questions, finds them answered, and comes out as the
same atoms on any machine that holds the answers, without asking anybody.

Nothing here talks to a model. Code that meets an unanswered question raises
`Needs`, and whoever called it decides who is asked. A run that was killed
carries on from the answers on disk.
"""

from __future__ import annotations

import hashlib
import json
import os
import tempfile
from collections.abc import Callable, Iterable, Mapping
from dataclasses import dataclass
from pathlib import Path
from typing import TypeVar

T = TypeVar("T")

READER = "reader"
WITNESS = "witness"


def digest(text: str) -> str:
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


@dataclass(frozen=True, slots=True)
class Question:
    seat: str
    prompt: str

    @property
    def key(self) -> str:
        return digest(f"{self.seat}\n{self.prompt}")


class Needs(Exception):
    """These questions have no answer yet."""

    def __init__(self, questions: Iterable[Question]):
        self.questions = list({question.key: question for question in questions}.values())
        super().__init__(f"{len(self.questions)} questions have no answer yet")


class Answers:
    """What has been answered so far, in memory and, given a folder, on disk."""

    def __init__(self, folder: Path | str | None = None):
        self.folder = Path(folder) if folder else None
        self._held: dict[str, dict[str, str]] = {}
        self.authors: dict[str, set[str]] = {}

    @classmethod
    def from_environment(cls, beside: Path | str = ".specgraph", environment: Mapping[str, str] = os.environ) -> Answers:
        """In the folder SPECGRAPH_READER_ANSWERS names, or in `answers` beside the database."""
        return cls(environment.get("SPECGRAPH_READER_ANSWERS", "").strip() or Path(beside) / "answers")

    def ask(self, question: Question) -> str:
        """The locked answer, or `Needs`."""
        record = self._record(question.key)
        if record is None:
            raise Needs([question])
        self.authors.setdefault(question.seat, set()).add(record["author"])
        return record["answer"]

    def put(self, question: Question, answer: str, author: str) -> None:
        """Lock an answer. The first one stays: asking again must not change what was read."""
        if not answer.strip():
            raise ValueError("an empty reply is not an answer")
        if self._record(question.key) is not None:
            return
        record = {
            "key": question.key, "seat": question.seat, "author": author,
            "answer": answer, "answer_sha256": digest(answer),
        }
        self._held[question.key] = record
        if self.folder:
            self._write(question.key, record)

    def forget(self, keys: Iterable[str]) -> None:
        """Drop answers that led nowhere, so that a later run may ask again."""
        for key in keys:
            self._held.pop(key, None)
            if self.folder:
                self._path(key).unlink(missing_ok=True)

    def _path(self, key: str) -> Path:
        assert self.folder is not None
        return self.folder / key[:2] / f"{key}.json"

    def _record(self, key: str) -> dict[str, str] | None:
        if key in self._held:
            return self._held[key]
        if not self.folder:
            return None
        try:
            record = json.loads(self._path(key).read_bytes().decode("utf-8"))
        except (OSError, ValueError):
            return None  # missing, cut short or damaged: the question counts as unanswered
        if not isinstance(record, dict) or record.get("key") != key:
            return None
        if digest(str(record.get("answer", ""))) != record.get("answer_sha256") or not record["answer"].strip():
            return None
        self._held[key] = record
        return record

    def _write(self, key: str, record: dict[str, str]) -> None:
        path = self._path(key)
        path.parent.mkdir(parents=True, exist_ok=True)
        handle, name = tempfile.mkstemp(dir=path.parent, prefix=".", suffix=".part")
        try:
            with os.fdopen(handle, "wb") as file:
                file.write(json.dumps(record, ensure_ascii=False, sort_keys=True).encode("utf-8"))
                file.flush()
                os.fsync(file.fileno())
            os.replace(name, path)
        except BaseException:
            Path(name).unlink(missing_ok=True)
            raise


def gather(tasks: Iterable[Callable[[], T]]) -> list[T]:
    """Run every task, and raise all their unanswered questions at once rather than one at a time."""
    results: list[T] = []
    waiting: list[Question] = []
    for task in tasks:
        try:
            results.append(task())
        except Needs as needs:
            waiting += needs.questions
    if waiting:
        raise Needs(waiting)
    return results

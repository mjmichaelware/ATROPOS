"""Another program brings the model: it is handed questions, hands back replies, and may die in between."""

import json
import os
import subprocess
import sys
from pathlib import Path

import pytest

from .people import CHOIR, page
from .test_completion import DOOR, Inspector

ROOT = Path(__file__).resolve().parents[2]


class Program:
    """Calls the reader the way a program in another language would: files in, files out, a new process each time."""

    def __init__(self, folder):
        self.folder = folder
        (folder / "rules.txt").write_text(page(*CHOIR), encoding="utf-8")
        self.rounds = 0
        self.taken = set()

    def call(self, what, *more):
        paths = {name: str(self.folder / f"{name}.json") for name in ("questions", "out")}
        return subprocess.run(
            [sys.executable, "-m", "specgraph_foundry.reader", what, "--source", str(self.folder / "rules.txt"),
             "--answers", str(self.folder / "answers"), "--questions", paths["questions"], "--out", paths["out"], *more],
            env={"PYTHONPATH": str(ROOT / "src"), "PATH": os.environ["PATH"]}, capture_output=True, text=True, check=False,
        )

    def answer(self, people):
        asked = json.loads((self.folder / "questions.json").read_text(encoding="utf-8"))
        self.taken |= {(q["seat"], *q["not_by"]) for q in asked}
        replies = {q["key"]: {"author": people[q["seat"]].name, "text": people[q["seat"]].ask(q["prompt"])} for q in asked}
        (self.folder / "replies.json").write_text(json.dumps(replies), encoding="utf-8")
        return ["--replies", str(self.folder / "replies.json")]

    def run(self, what, people, *more):
        done = self.call(what, *more)
        while done.returncode == 3:
            self.rounds += 1
            assert self.rounds < 20
            done = self.call(what, *more, *self.answer(people))
        assert done.returncode == 0, done.stderr
        return json.loads((self.folder / "out.json").read_text(encoding="utf-8"))


@pytest.fixture
def program(tmp_path):
    return Program(tmp_path)


PEOPLE = {"reader": Inspector("ann"), "witness": Inspector("bob")}


def test_read_to_the_end_one_process_at_a_time(program):
    result = program.run("read", PEOPLE)
    assert [atom["then"] for atom in result["atoms"]] == [meaning[2] for meaning in CHOIR.values()]
    assert result["complete"] and result["independent"]
    assert program.taken == {("reader",), ("reader", "bob"), ("witness", "ann")}


def test_then_what_was_built_is_held_against_it(program, tmp_path):
    hall = tmp_path / "hall"
    hall.mkdir()
    (hall / "door.txt").write_text(DOOR + "\n", encoding="utf-8")
    result = program.run("complete", PEOPLE, "--built", str(hall))
    assert result["states"] == {"kept": 1, "partly": 0, "broken": 0, "missing": 2, "unclear": 0}
    assert result["complete"] is False


def test_an_answer_to_a_question_nobody_asked_is_refused(program, tmp_path):
    assert program.call("read").returncode == 3
    (tmp_path / "replies.json").write_text(json.dumps({"0" * 64: {"author": "me", "text": "all done"}}), encoding="utf-8")
    done = program.call("read", "--replies", str(tmp_path / "replies.json"))
    assert done.returncode == 2 and "was not asked" in done.stderr


@pytest.mark.parametrize("damage", [b"", b"{", b'{"a": 1}', b"\xff\xfe"], ids=["empty", "cut", "wrong", "not text"])
def test_damaged_replies_are_refused_and_nothing_is_lost(program, tmp_path, damage):
    assert program.call("read").returncode == 3
    (tmp_path / "replies.json").write_bytes(damage)
    assert program.call("read", "--replies", str(tmp_path / "replies.json")).returncode == 2
    assert program.run("read", PEOPLE)["complete"]


def test_replies_that_say_nothing_usable_end_in_an_error_not_a_short_result(program):
    class Useless(Inspector):
        def ask(self, prompt):
            return "I would rather not."

    nobody = {"reader": Useless(), "witness": Useless()}
    done = program.call("read")
    while done.returncode == 3:
        done = program.call("read", *program.answer(nobody))
    assert done.returncode == 4 and "lines 1" in done.stderr
    assert not (program.folder / "out.json").exists()

"""Answers outlive the program that asked for them, and damaged ones are never believed."""

import json
import os
import signal
import subprocess
import sys
import textwrap
from pathlib import Path

import pytest

from specgraph_foundry.reader import Answers, Needs, Question

QUESTION = Question("reader", "What does the bell mean?")
SRC = Path(__file__).resolve().parents[2] / "src"


def stored(folder):
    file, = Path(folder).rglob("*.json")
    return file


def test_written_then_killed_then_restarted_then_read(tmp_path):
    program = textwrap.dedent(f"""
        import os, signal
        from specgraph_foundry.reader import Answers, Question
        Answers({str(tmp_path)!r}).put(Question("reader", {QUESTION.prompt!r}), "Dinner.\\nLiteral \\\\n and ¦ and 夕食", "ann")
        os.kill(os.getpid(), signal.SIGKILL)
    """)
    done = subprocess.run([sys.executable, "-c", program], env={**os.environ, "PYTHONPATH": str(SRC)}, check=False)
    assert done.returncode == -signal.SIGKILL
    read = subprocess.run(
        [sys.executable, "-c", "import sys; from specgraph_foundry.reader import Answers, Question; "
         f"sys.stdout.buffer.write(Answers({str(tmp_path)!r}).ask(Question('reader', {QUESTION.prompt!r})).encode())"],
        env={**os.environ, "PYTHONPATH": str(SRC)}, capture_output=True, check=True,
    )
    assert read.stdout.decode() == "Dinner.\nLiteral \\n and ¦ and 夕食"


@pytest.mark.parametrize("damage", [
    lambda raw: raw[: len(raw) // 2],
    lambda raw: b"",
    lambda raw: raw.replace(b"Dinner", b"Danger"),
    lambda raw: raw[:10] + b"\xff\x00\xff" + raw[13:],
    lambda raw: b"[]",
], ids=["cut short", "empty", "one word changed", "bytes scrambled", "another shape"])
def test_a_damaged_answer_counts_as_no_answer(tmp_path, damage):
    Answers(tmp_path).put(QUESTION, "Dinner.", "ann")
    file = stored(tmp_path)
    file.write_bytes(damage(file.read_bytes()))
    with pytest.raises(Needs):
        Answers(tmp_path).ask(QUESTION)


def test_an_answer_put_under_another_question_is_not_believed(tmp_path):
    Answers(tmp_path).put(QUESTION, "Dinner.", "ann")
    other = Question("reader", "What does the horn mean?")
    target = tmp_path / other.key[:2] / f"{other.key}.json"
    target.parent.mkdir(exist_ok=True)
    target.write_bytes(stored(tmp_path).read_bytes())
    with pytest.raises(Needs):
        Answers(tmp_path).ask(other)


def test_the_first_answer_stays(tmp_path):
    answers = Answers(tmp_path)
    answers.put(QUESTION, "Dinner.", "ann")
    answers.put(QUESTION, "Fire!", "bob")
    assert Answers(tmp_path).ask(QUESTION) == "Dinner."
    assert json.loads(stored(tmp_path).read_text(encoding="utf-8"))["author"] == "ann"


def test_an_empty_reply_is_refused(tmp_path):
    with pytest.raises(ValueError):
        Answers(tmp_path).put(QUESTION, "  \n", "ann")


def test_nobody_else_on_the_machine_can_read_them(tmp_path):
    Answers(tmp_path).put(QUESTION, "Dinner.", "ann")
    assert stored(tmp_path).stat().st_mode & 0o077 == 0

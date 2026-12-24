"""One step at a time, for a program that has models of its own.

    python -m specgraph_foundry.reader read --source FILE --answers DIR --questions FILE --out FILE [--replies FILE]
    python -m specgraph_foundry.reader complete --built DIR ... (the same; --source may name several documents)

The other program asks its models, writes the replies down and calls again:

    exit 0   the result is in --out
    exit 3   somebody has to answer first: --questions holds [{"key", "seat", "prompt", "not_by"}, ...]
    exit 4   part of it got no usable answer; standard error says which, and calling again asks again
    exit 2   called the wrong way

--replies holds {key: {"author": who, "text": what they said}}. Replies to the
`reader` and the `witness` should come from two different models: `not_by`
names whoever sat in the other seat so far. If they cannot, the result says so.
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

from ..errors import SpecGraphError
from .completion import check
from .pipeline import read_text
from .questions import READER, WITNESS, Answers, Needs, Question, gather
from .slot import ReadingIncomplete


def main(arguments: list[str] | None = None) -> int:
    asked = _arguments().parse_args(arguments)
    answers = Answers(asked.answers)
    try:
        if asked.what == "read" and len(asked.source) > 1:
            raise ValueError("read takes one document at a time")
        if asked.replies:
            _take(asked, answers)
        result = _run(asked, answers)
    except Needs as needs:
        other = {READER: sorted(answers.authors.get(WITNESS, ())), WITNESS: sorted(answers.authors.get(READER, ()))}
        _write(asked.questions, [
            {"key": q.key, "seat": q.seat, "prompt": q.prompt, "not_by": other[q.seat]} for q in needs.questions
        ])
        return 3
    except SpecGraphError as error:
        print(error, file=sys.stderr)
        return 4
    except (OSError, ValueError, KeyError, TypeError) as error:
        print(f"{type(error).__name__}: {error}", file=sys.stderr)
        return 2
    _write(asked.out, result)
    return 0


def _run(asked: argparse.Namespace, answers: Answers) -> dict[str, object]:
    texts = {str(path): path.read_bytes().decode("utf-8") for path in asked.source}
    readings = gather([lambda text=text: read_text(text, answers) for text in texts.values()])
    for reading in readings:
        if not reading.complete:
            answers.forget(reading.spent)
            raise ReadingIncomplete(reading)
    if asked.what == "read":
        return readings[0].to_dict()
    return check(dict(zip(texts, readings)), asked.built, answers, without=asked.source).to_dict()


def _take(asked: argparse.Namespace, answers: Answers) -> None:
    """Lock the replies. Each must belong to a question that was handed out, so nobody can answer one of their own."""
    handed_out = {
        entry["key"]: Question(entry["seat"], entry["prompt"])
        for entry in json.loads(asked.questions.read_bytes().decode("utf-8"))
    }
    for key, reply in json.loads(asked.replies.read_bytes().decode("utf-8")).items():
        question = handed_out.get(key)
        if question is None or question.key != key:
            raise ValueError(f"a reply to a question that was not asked: {key[:16]}")
        if reply["text"].strip():
            answers.put(question, reply["text"], reply["author"])


def _write(path: Path, value: object) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    unfinished = path.with_name(path.name + ".part")
    unfinished.write_bytes(json.dumps(value, ensure_ascii=False, indent=1).encode("utf-8"))
    unfinished.replace(path)


def _arguments() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(prog="python -m specgraph_foundry.reader")
    parser.add_argument("what", choices=("read", "complete"))
    parser.add_argument("--source", type=Path, nargs="+", required=True)
    parser.add_argument("--answers", type=Path, required=True)
    parser.add_argument("--questions", type=Path, required=True)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--replies", type=Path)
    parser.add_argument("--built", type=Path, default=Path("."))
    return parser


if __name__ == "__main__":
    raise SystemExit(main())

"""One passage, read one way: ask, keep what holds up, ask again for what is left.

What code can check is checked here: the quoted words are really in the text,
every line is accounted for, no field is empty, nothing is waved off in bulk.
Whether the reading is right is not something code can say.
"""

from __future__ import annotations

from dataclasses import dataclass, field

from . import prompts
from .passages import Passage, cited, compact, quoted_in
from .questions import READER, Answers, Question
from .replies import named, rows

TURNS = 4
NOISE_AT_ONCE = 60
NEAR = 40
STRENGTHS = ("must", "should", "may")
FELL = "fell"


@dataclass(frozen=True, slots=True)
class Entry:
    """One thing a reader said, with the lines it rests on."""

    kind: str
    lines: frozenset[int]
    strength: str = ""
    when: str = ""
    then: str = ""
    other: str = ""


@dataclass(slots=True)
class Heard:
    """Everything usable one way of reading gave for one passage, and the questions that led nowhere."""

    way: str
    entries: list[Entry] = field(default_factory=list)
    unread: set[int] = field(default_factory=set)
    spent: list[str] = field(default_factory=list)


def parse(reply: str, lines: dict[int, str]) -> tuple[list[Entry], list[str]]:
    """The entries that hold up, and why each of the others was refused."""
    good: list[Entry] = []
    refused: list[str] = []
    for row in rows(reply):
        kind = named(row[0], ("A", "N", "U", "X"))
        if kind is None or len(row) < 2:
            continue
        entry = _entry(kind, row, lines)
        if isinstance(entry, str):
            refused.append(f"{entry}: {' ¦ '.join(row)[:90]}")
        elif entry not in good:
            good.append(entry)
    return good, refused


def _entry(kind: str, row: list[str], lines: dict[int, str]) -> Entry | str:
    try:
        own = cited(row[1]) & lines.keys()
    except ValueError:
        return "line numbers unreadable"
    if not own:
        return "cites no line of this text"
    needed = {"A": 6, "N": 3, "U": 3, "X": 5}[kind]
    if len(row) < needed or not all(row[:needed]):
        return "a field is missing"
    if kind == "N":
        return Entry("N", frozenset(own)) if len(own) <= NOISE_AT_ONCE else "too many lines called noise at once"
    if kind == "U":
        readings = (row[3:5] + ["", ""])[:2]
        return Entry("U", frozenset(own), when=readings[0], then=row[2], other=readings[1])
    placed = place(row[3] if kind == "A" else row[2], own, lines)
    if placed is None:
        return "the quoted words are not in the text there"
    if kind == "X":
        return Entry("X", frozenset(placed), FELL, when=row[4], then=row[3])
    strength = named(row[2], STRENGTHS)
    if strength is None:
        return "strength must be must, should or may"
    return Entry("A", frozenset(placed), strength, row[4], row[5], row[6] if len(row) > 6 else "")


def place(quote: str, own: set[int], lines: dict[int, str]) -> set[int] | None:
    """The cited lines when the quote is on them; with the right line added when it is close by; else None."""
    if quoted_in(quote, " ".join(lines[n] for n in sorted(own))):
        return own
    order = sorted(lines)
    found: list[set[int]] = []
    for width in (1, 2, 3):
        for start in range(len(order) - width + 1):
            window = order[start:start + width]
            if quoted_in(quote, " ".join(lines[n] for n in window)):
                found.append(set(window))
        if found:
            break

    def distance(window: set[int]) -> int:
        return min(abs(a - b) for a in window for b in own)

    best = min(found, key=distance, default=None)
    return own | best if best is not None and distance(best) <= NEAR else None


def read_passage(way: str, passage: Passage, answers: Answers) -> Heard:
    """Ask until every line is accounted for, at most `TURNS` times. What is still open stays in `unread`."""
    heard = Heard(way, unread=set(passage.lines))
    refused: list[str] = []
    asked: list[str] = []
    for turn in range(TURNS):
        question = Question(READER, _prompt(way, passage, heard, refused, turn))
        good, refused = parse(answers.ask(question), passage.lines)
        asked.append(question.key)
        heard.entries += [entry for entry in good if entry not in heard.entries]
        for entry in good:
            heard.unread -= entry.lines
        if not heard.unread:
            return heard
    heard.spent = asked if not heard.entries else asked[1:]
    return heard


def _prompt(way: str, passage: Passage, heard: Heard, refused: list[str], turn: int) -> str:
    if not heard.entries:
        note = "; ".join(refused[:12]) or "no line of it followed the answer form"
        return prompts.read(way, passage.numbered(), passage.before) + (
            prompts.again(f"{note} (try {turn + 1})") if turn else "")
    near = {n for n in passage.lines if any(abs(n - missing) <= 4 for missing in heard.unread)}
    return prompts.read(way, passage.numbered(near), "", compact(heard.unread), "; ".join(refused[:12]))

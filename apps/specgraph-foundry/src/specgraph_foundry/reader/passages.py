"""Cutting a text into numbered lines a reader can cite, and into passages small enough to ask about.

Numbers are addresses, not meaning. A long line is cut at sentence ends so that
one address does not cover a whole page; a cut in the wrong place costs nothing,
because an answer may cite as many addresses as it needs.
"""

from __future__ import annotations

import re
from dataclasses import dataclass

LONG_LINE = 240
PASSAGE_CHARACTERS = 12_000
CONTEXT_LINES = 6

_SENTENCE_END = re.compile(r"(?<=[.!?;:])\s+|(?<=[。！？；])")


@dataclass(frozen=True, slots=True)
class Unit:
    number: int
    text: str
    byte_start: int
    byte_end: int
    line: int


@dataclass(frozen=True, slots=True)
class Passage:
    name: str
    lines: dict[int, str]
    before: str = ""

    def numbered(self, only: set[int] | None = None) -> str:
        return "\n".join(f"{n}\t{t}" for n, t in self.lines.items() if only is None or n in only)


def units_of(text: str) -> list[Unit]:
    """Every part of the text that holds a letter or a digit, in any script, with its exact bytes."""
    found: list[Unit] = []
    offset = 0
    for line_number, line in enumerate(text.splitlines(keepends=True), 1):
        cursor = 0
        for part in _parts(line):
            start = line.index(part, cursor)
            cursor = start + len(part)
            if any(character.isalnum() for character in part):
                begin = offset + len(line[:start].encode("utf-8"))
                found.append(Unit(len(found) + 1, part, begin, begin + len(part.encode("utf-8")), line_number))
        offset += len(line.encode("utf-8"))
    return found


def _parts(line: str) -> list[str]:
    whole = line.strip()
    if len(whole) <= LONG_LINE:
        return [whole] if whole else []
    return [part.strip() for part in _SENTENCE_END.split(whole) if part and part.strip()]


def passages_of(units: list[Unit], limit: int = PASSAGE_CHARACTERS) -> list[Passage]:
    """Passages of about `limit` characters, cut where the source leaves a gap when there is one near."""
    cuts: list[list[Unit]] = [[]]
    size = 0
    for index, unit in enumerate(units):
        cost = len(unit.text) + 8
        gap = index > 0 and unit.line - units[index - 1].line > 1
        if cuts[-1] and (size + cost > limit or (gap and size > limit * 0.7)):
            cuts.append([])
            size = 0
        cuts[-1].append(unit)
        size += cost
    result = []
    for index, cut in enumerate(cuts):
        if cut:
            before = "\n".join(unit.text for unit in cuts[index - 1][-CONTEXT_LINES:]) if index else ""
            result.append(Passage(f"p{index + 1}", {unit.number: unit.text for unit in cut}, before))
    return result


def cited(spec: str) -> set[int]:
    """The numbers in something like `12-15, 19`. Raises ValueError when it is anything else."""
    numbers: set[int] = set()
    for part in re.split(r"[,;]\s*", spec.strip()):
        match = re.fullmatch(r"(\d{1,9})(?:\s*[-–]\s*(\d{1,9}))?", part.strip())
        if not match:
            raise ValueError(f"not a line number: {part[:40]!r}")
        first, last = int(match[1]), int(match[2] or match[1])
        if last - first > 100_000:
            raise ValueError("a range that long is not a citation")
        numbers |= set(range(first, last + 1))
    return numbers


def compact(numbers: set[int]) -> str:
    """The reverse of `cited`."""
    runs: list[list[int]] = []
    for number in sorted(numbers):
        if runs and number == runs[-1][1] + 1:
            runs[-1][1] = number
        else:
            runs.append([number, number])
    return ", ".join(str(a) if a == b else f"{a}-{b}" for a, b in runs)


def plain(text: str) -> str:
    """Text with case, punctuation and spacing taken out, for asking whether a quote is really there."""
    return re.sub(r"[\W_]+", " ", text.casefold()).strip()


def quoted_in(quote: str, text: str) -> bool:
    """Whether the quote is in the text as whole words. Scripts without spaces are compared as they run."""
    wanted, there = plain(quote), plain(text)
    if not wanted:
        return False
    if any(ord(character) > 0x2E7F for character in wanted):
        return wanted.replace(" ", "") in there.replace(" ", "")
    return f" {wanted} " in f" {there} "

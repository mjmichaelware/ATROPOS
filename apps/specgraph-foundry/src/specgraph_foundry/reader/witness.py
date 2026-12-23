"""The second judge, who has not seen the first.

Two conclusions that come to the same thing settle a group. Where they differ,
both seats look again at the two conclusions side by side, without being told
whose is whose, and must copy the words that decide it. If they still do not
agree, the text does not say, and it goes to the author as a question.
"""

from __future__ import annotations

import hashlib
from dataclasses import dataclass, field

from . import prompts
from .grouping import Group
from .judging import Bench, Conclusion, hold, judge
from .passages import Passage, compact, quoted_in
from .questions import READER, WITNESS, Answers, gather
from .replies import named, rows

AGREED = "both judges, separately"
LOOKED_AGAIN = "both judges, on a second look"


@dataclass(frozen=True, slots=True)
class Case:
    """Two conclusions on one group. `p` is shown first; which judge it belongs to is not said."""

    group: Group
    first: Conclusion
    second: Conclusion

    @property
    def swapped(self) -> bool:
        text = f"{self.group.name}|{self.first}|{self.second}"
        return hashlib.sha256(text.encode()).digest()[0] % 2 == 1

    def side(self, letter: str) -> Conclusion:
        return self.first if (letter == "P") != self.swapped else self.second

    def shown(self) -> str:
        where = compact(set(self.group.lines))
        return (f"{self.group.name} lines {where}\n"
                f"  P: {self.side('P')}\n  Q: {self.side('Q')}")


@dataclass(slots=True)
class Settled:
    """What the two judges ended on for every group, and how."""

    made: dict[str, Conclusion] = field(default_factory=dict)
    how: dict[str, str] = field(default_factory=dict)
    left: list[str] = field(default_factory=list)
    spent: list[str] = field(default_factory=list)
    looked_again: int = 0


def settle(passage: Passage, groups: list[Group], answers: Answers) -> Settled:
    """Two blind judgements, then a second look by both wherever they part."""
    first, second = gather([
        lambda: judge(READER, passage, groups, answers),
        lambda: judge(WITNESS, passage, groups, answers),
    ])
    result = Settled(left=sorted({*first.left, *second.left}), spent=first.spent + second.spent)
    cases: list[Case] = []
    for group in groups:
        a, b = first.made.get(group.name), second.made.get(group.name)
        if a is None or b is None:
            continue
        if _identical(a, b):
            result.made[group.name], result.how[group.name] = a, AGREED
        else:
            cases.append(Case(group, a, b))
    if cases:
        _look_again(passage, cases, answers, result)
    return result


def _identical(a: Conclusion, b: Conclusion) -> bool:
    """Whether two conclusions are the same without anyone having to interpret them."""
    if a.claims and b.claims:
        return {(c.strength, c.when, c.then, c.other) for c in a.claims} == {
            (c.strength, c.when, c.then, c.other) for c in b.claims}
    if a.question or b.question:
        return bool(a.question and b.question)
    if a.same_as or b.same_as:
        return a.same_as == b.same_as
    return not a.claims and not b.claims


def _look_again(passage: Passage, cases: list[Case], answers: Answers, result: Settled) -> None:
    def bench(seat: str) -> Bench:
        def ask(batch: list[Case], refused: str) -> str:
            return prompts.settle(passage.numbered(), "\n".join(case.shown() for case in batch), refused)
        return hold(seat, cases, lambda case: case.group.name, ask,
                    lambda reply, batch: _rulings(reply, batch, passage.lines), answers)

    ours, theirs = gather([lambda: bench(READER), lambda: bench(WITNESS)])
    result.spent += ours.spent + theirs.spent
    result.looked_again = len(cases)
    for case in cases:
        name = case.group.name
        a, b = ours.made.get(name), theirs.made.get(name)
        if a is None or b is None:
            result.left.append(name)
            continue
        result.made[name] = _together(case, a, b)
        result.how[name] = "the author has to say" if result.made[name].question else LOOKED_AGAIN


def _together(case: Case, a: tuple[str, str], b: tuple[str, str]) -> Conclusion:
    """One conclusion when both rulings point the same way, else a question for the author."""
    kinds = {a[0], b[0]}
    if "OPEN" not in kinds:
        if kinds == {"SAME"}:
            return case.side(a[1])
        if kinds <= {"SAME", "PICK"} and a[1] == b[1]:
            return case.side(a[1])
        if kinds == {"BOTH"} and case.first.claims and case.second.claims:
            return Conclusion(case.first.claims + case.second.claims)
    asked = next((text for kind, text in (a, b) if kind == "OPEN"), "")
    return Conclusion(question=asked or f"Which is meant: {case.side('P')} -- or: {case.side('Q')}?")


def _rulings(reply: str, cases: list[Case], lines: dict[int, str]) -> dict[str, tuple[str, str]]:
    by_name = {case.group.name.casefold(): case for case in cases}
    made: dict[str, tuple[str, str]] = {}
    for row in rows(reply):
        case = by_name.get(row[0].strip(".: ").casefold())
        kind = named(row[1], ("SAME", "PICK", "BOTH", "OPEN"))
        if case is None or kind is None or case.group.name in made:
            continue
        rest = row[2:] + ["", ""]
        side = named(rest[0], ("P", "Q"))
        if kind == "BOTH":
            made[case.group.name] = ("BOTH", "")
        elif kind == "OPEN" and rest[0]:
            made[case.group.name] = ("OPEN", rest[0])
        elif kind == "SAME" and side:
            made[case.group.name] = ("SAME", side)
        elif kind == "PICK" and side and quoted_in(rest[1], " ".join(lines[n] for n in sorted(case.group.lines))):
            made[case.group.name] = ("PICK", side)
    return made

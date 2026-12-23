"""Judging the readers' answers against the original words.

A judge names the group, says what to make of it, and points at answers by
number. Code turns that into a conclusion: what is asked for on those lines, or
that nothing is. A verdict that makes no sense for its group is asked again.
"""

from __future__ import annotations

from collections.abc import Callable
from dataclasses import dataclass, field

from . import prompts
from .grouping import Group
from .passages import Passage, cited
from .questions import Answers, Question, gather
from .reading import FELL, STRENGTHS, TURNS
from .replies import named, rows

BATCH = 30
VERDICTS = ("SAME", "MERGE", "TWO", "SPLIT", "DUP", "DROP", "ANSWERED", "OPEN")


@dataclass(frozen=True, slots=True)
class Claim:
    """One thing that must hold, as a judge left it."""

    strength: str
    when: str
    then: str
    other: str = ""
    lines: frozenset[int] = frozenset()

    def __str__(self) -> str:
        reading = f" (or, read another way: {self.other})" if self.other else ""
        return f"{self.strength} ¦ {self.when} ¦ {self.then}{reading}"


@dataclass(frozen=True, slots=True)
class Conclusion:
    """What one judge made of one group: claims, or a reason there are none, or a question."""

    claims: tuple[Claim, ...] = ()
    reason: str = ""
    question: str = ""
    same_as: str = ""

    def __str__(self) -> str:
        if self.question:
            return f"the words leave this open: {self.question}"
        if self.same_as:
            return f"it only repeats {self.same_as}"
        if not self.claims:
            return f"nothing is asked for here ({self.reason})"
        return " // ".join(str(claim) for claim in self.claims)


@dataclass(slots=True)
class Bench:
    """One judge's conclusions on a passage, the groups left without one, and the questions that led nowhere."""

    made: dict[str, Conclusion] = field(default_factory=dict)
    left: list[str] = field(default_factory=list)
    spent: list[str] = field(default_factory=list)


def judge(seat: str, passage: Passage, groups: list[Group], answers: Answers) -> Bench:
    """Every group judged by whoever sits in `seat`, in an order of answers of its own."""
    def ask(batch: list[Group], refused: str) -> str:
        return prompts.judge(passage.numbered(), "\n".join(group.shown(seat) for group in batch), refused)

    def read(reply: str, batch: list[Group]) -> dict[str, Conclusion]:
        return conclusions(reply, batch, seat, passage.lines)

    return hold(seat, groups, lambda group: group.name, ask, read, answers)


def hold(seat: str, items: list, name: Callable, ask: Callable, read: Callable, answers: Answers) -> Bench:
    """Put items to a seat in batches, at once, and keep asking about those that got no usable line."""
    batches = [items[start:start + BATCH] for start in range(0, len(items), BATCH)]
    bench = Bench()
    for part in gather([lambda batch=batch: _hold_one(seat, batch, name, ask, read, answers) for batch in batches]):
        bench.made.update(part.made)
        bench.left += part.left
        bench.spent += part.spent
    return bench


def _hold_one(seat: str, batch: list, name: Callable, ask: Callable, read: Callable, answers: Answers) -> Bench:
    bench, want = Bench(), batch
    asked: list[str] = []
    for turn in range(TURNS):
        missing = ", ".join(str(name(item)) for item in want)
        question = Question(seat, ask(want, f"no usable line for {missing} (try {turn + 1})" if turn else ""))
        made = read(answers.ask(question), want)
        asked.append(question.key)
        bench.made.update(made)
        want = [item for item in want if name(item) not in made]
        if not want:
            return bench
    bench.left = [name(item) for item in want]
    bench.spent = asked[1:] if bench.made else asked
    return bench


def conclusions(reply: str, groups: list[Group], salt: str, lines: dict[int, str]) -> dict[str, Conclusion]:
    """The verdicts in a reply that make sense for these groups."""
    by_name = {group.name.casefold(): group for group in groups}
    earlier = {group.name: position for position, group in enumerate(groups)}
    made: dict[str, Conclusion] = {}
    for row in rows(reply):
        group = by_name.get(row[0].strip(".: ").casefold())
        verdict = named(row[1], VERDICTS) if len(row) > 2 else None
        if group is None or verdict is None or group.name in made:
            continue
        conclusion = _conclusion(verdict, row[2:], group, salt, lines, earlier)
        if conclusion is not None:
            made[group.name] = conclusion
    return made


def _conclusion(verdict: str, rest: list[str], group: Group, salt: str,
                lines: dict[int, str], earlier: dict[str, int]) -> Conclusion | None:
    if group.question:
        if verdict == "OPEN" and rest[0]:
            return Conclusion(question=rest[0])
        if verdict == "ANSWERED" and len(rest) > 1 and rest[1]:
            try:
                settled = cited(rest[0]) & lines.keys()
            except ValueError:
                return None
            return Conclusion(reason=f"the text settles it: {rest[1]}") if settled else None
        return _repeat(rest[0], group, earlier) if verdict == "DUP" else None
    if verdict in ("SAME", "TWO"):
        picks = [_pick(value, group, salt) for value in rest if value]
        if not picks or None in picks or (verdict == "SAME" and len(picks) != 1) or len(set(picks)) != len(picks):
            return None
        return Conclusion(tuple(
            Claim(entry.strength, entry.when, entry.then, lines=group.lines if verdict == "SAME" else entry.lines)
            for entry in sorted((group.entries[i] for i in picks), key=lambda entry: sorted(entry.lines))
        ))
    if verdict in ("MERGE", "SPLIT"):
        strength = named(rest[0], STRENGTHS + ((FELL,) if verdict == "MERGE" else ()))
        needed = 3 if verdict == "MERGE" else 4
        if strength is None or len(rest) < needed or not all(rest[:needed]):
            return None
        return Conclusion((Claim(strength, rest[1], rest[2], rest[3] if verdict == "SPLIT" else "", group.lines),))
    if verdict == "DUP":
        return _repeat(rest[0], group, earlier)
    return Conclusion(reason=rest[0]) if verdict == "DROP" and rest[0] else None


def _repeat(value: str, group: Group, earlier: dict[str, int]) -> Conclusion | None:
    target = next((name for name in earlier if name.casefold() == value.strip(".: ").casefold()), None)
    return Conclusion(same_as=target) if target and earlier[target] < earlier[group.name] else None


def _pick(value: str, group: Group, salt: str) -> int | None:
    """The entry a judge means by a number, which depends on the order that judge was shown."""
    order = group.order(salt)
    return order[int(value) - 1] if value.isdigit() and 1 <= int(value) <= len(order) else None

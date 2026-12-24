"""A whole text, from its bytes to what it asks for.

Three blind readings of every passage, two blind judgements of what they found,
a second look where the judges part, then what each atom is about and how the
atoms bear on each other. Every step either has its answers or raises `Needs`,
so the same call can be repeated until nothing is missing.
"""

from __future__ import annotations

import hashlib
from dataclasses import asdict, dataclass, field, replace

from .disputes import question_for, settle_disputes
from .grouping import Group, groups_of
from .judging import Claim, Conclusion
from .passages import PASSAGE_CHARACTERS, Passage, Unit, cited, compact, passages_of, plain, units_of
from .prompts import WAYS
from .questions import READER, WITNESS, Answers, gather
from .reading import FELL, read_passage
from .sorting import Link, Sorted, link, sort
from .witness import Settled, settle


@dataclass(frozen=True, slots=True)
class Atom:
    """One thing the text asks for, with where it says so and how sure that is."""

    number: int
    strength: str
    when: str
    then: str
    other_reading: str
    lines: str
    line_start: int
    line_end: int
    byte_start: int
    byte_end: int
    quote: str
    readings: tuple[str, ...]
    settled_by: str
    kinds: tuple[str, ...] = ()
    checks: tuple[str, ...] = ()
    part: str = ""

    @property
    def statement(self) -> str:
        """The atom as one line. A condition is kept apart from what it conditions."""
        return self.then if self.when.strip().casefold() in ("", "always") else f"{self.when}: {self.then}"


@dataclass(slots=True)
class Reading:
    """Everything a text was found to ask for, and everything that could not be settled."""

    source_sha256: str
    atoms: list[Atom] = field(default_factory=list)
    links: list[Link] = field(default_factory=list)
    questions: list[dict[str, str]] = field(default_factory=list)
    disputed: list[int] = field(default_factory=list)
    """Atoms that wait for the author, because another atom contradicts them."""
    overruled: list[dict[str, str]] = field(default_factory=list)
    """What the author asked for and then put something else above, with the lines that do so."""
    fallen: list[dict[str, str]] = field(default_factory=list)
    dropped: list[dict[str, str]] = field(default_factory=list)
    unread: list[int] = field(default_factory=list)
    unjudged: list[str] = field(default_factory=list)
    unlinked: list[str] = field(default_factory=list)
    unsorted: list[int] = field(default_factory=list)
    thin_lines: int = 0
    looked_again: int = 0
    line_count: int = 0
    readers: list[str] = field(default_factory=list)
    witnesses: list[str] = field(default_factory=list)
    spent: list[str] = field(default_factory=list)

    @property
    def complete(self) -> bool:
        """Whether every line was accounted for and every answer judged. Says nothing about being right."""
        return not self.unread and not self.unjudged and not self.unlinked

    @property
    def independent(self) -> bool:
        """Whether the second judge was somebody else, rather than the same model asked twice."""
        return not set(self.readers) & set(self.witnesses)

    def to_dict(self) -> dict[str, object]:
        return {
            **asdict(self), "complete": self.complete, "independent": self.independent,
            "atoms": [{**asdict(atom), "statement": atom.statement} for atom in self.atoms],
        }


def read_text(text: str, answers: Answers, limit: int = PASSAGE_CHARACTERS) -> Reading:
    """What this text asks for. Raises `Needs` while questions are open."""
    units = units_of(text)
    place = {unit.number: unit for unit in units}
    raw = text.encode("utf-8")
    result = Reading(hashlib.sha256(raw).hexdigest(), line_count=len(units))
    passages = passages_of(units, limit)
    answers.authors.clear()
    jobs = [(passage, way) for passage in passages for way in WAYS]
    heard = gather([lambda p=passage, w=way: read_passage(w, p, answers) for passage, way in jobs])
    by_passage = {p.name: [h for (q, _), h in zip(jobs, heard) if q.name == p.name] for p in passages}
    for readings in by_passage.values():
        nobody = set.intersection(*(h.unread for h in readings))
        result.unread += sorted({place[number].line for number in nobody})
        result.thin_lines += len(set.union(*(h.unread for h in readings)) - nobody)
        result.spent += [key for h in readings for key in h.spent]
    grouped = {p.name: groups_of(by_passage[p.name]) for p in passages}
    settled = gather([lambda p=p: settle(p, grouped[p.name], answers) for p in passages if grouped[p.name]])
    claims: list[Kept] = []
    for passage, outcome in zip([p for p in passages if grouped[p.name]], settled):
        claims += _collect(passage, grouped[passage.name], outcome, result, place)
    claims = _said_once(claims)
    numbered = {n: claim for n, (claim, _, _) in enumerate(claims, 1)}
    (kinds, bench), (links, unlinked, spent) = gather([lambda: sort(numbered, answers), lambda: link(numbered, answers)])
    result.spent += bench.spent + spent
    result.unsorted = [n for n in numbered if n not in kinds]
    result.unlinked = unlinked
    decided = settle_disputes(links, numbered, passages, answers)
    result.unjudged += decided.left
    result.spent += decided.spent
    result.links = [
        found for found in links if found not in decided.dismissed and not {found.first, found.second} & set(decided.overruled)
    ]
    waiting = [found for found in decided.open if found in result.links]
    result.disputed = sorted({number for found in waiting for number in (found.first, found.second)})
    for found in waiting:
        lines = _where(numbered[found.first].lines | numbered[found.second].lines, place)
        _ask_once(result.questions, lines, question_for(found, numbered))
    result.overruled = [{
        "lines": _where(numbered[number].lines, place), "said": numbered[number].then,
        "stands": numbered[stands].then, "by_lines": _where(by, place),
    } for number, (stands, by) in sorted(decided.overruled.items())]
    result.atoms = [
        _atom(n, claim, group, how, kinds.get(n, Sorted()), place, raw)
        for n, (claim, group, how) in enumerate(claims, 1) if n not in decided.overruled
    ]
    result.readers = sorted(answers.authors.get(READER, ()))
    result.witnesses = sorted(answers.authors.get(WITNESS, ()))
    return result


Kept = tuple[Claim, Group, str]


def _said_once(claims: list[Kept]) -> list[Kept]:
    """The same words in two passages are one atom that rests on both. Anything less alike is left to be linked."""
    first: dict[tuple[str, str, str], Kept] = {}
    for claim, group, how in claims:
        words = (claim.strength, plain(claim.when), plain(claim.then))
        before = first.get(words)
        if before:
            lines = before[0].lines | claim.lines
            ways = tuple(sorted({*before[1].ways, *group.ways}))
            first[words] = (replace(before[0], lines=lines), replace(before[1], ways=ways), before[2])
        else:
            first[words] = (claim, group, how)
    return list(first.values())


def _collect(passage: Passage, groups: list[Group], outcome: Settled, result: Reading,
             place: dict[int, Unit]) -> list[Kept]:
    """The claims of one passage; everything that is not a claim is put where it can be seen."""
    result.looked_again += outcome.looked_again
    result.spent += outcome.spent
    result.unjudged += [f"{passage.name} {name}" for name in outcome.left]
    kept: list[Kept] = []
    asked: list[tuple[Group, str]] = []
    also: dict[str, frozenset[int]] = {}
    for group in groups:
        made = outcome.made.get(group.name)
        if made is None:
            continue
        if made.question:
            asked.append((group, made.question))
        elif not made.claims:
            name, end = _followed(group.name, outcome)
            if end is None:
                asked.append((group, f"Is this asked for: {group.entries[0].then}?"))
            elif end.claims or end.question:
                also[name] = also.get(name, frozenset()) | group.lines
            else:
                result.dropped.append({
                    "lines": _where(group.lines, place), "said": group.entries[0].then, "why": end.reason,
                })
        for claim in made.claims:
            if claim.strength == FELL:
                result.fallen.append({"lines": _where(claim.lines or group.lines, place), "claim": claim.then, "why": claim.when})
            else:
                kept.append((claim, group, outcome.how[group.name]))
    for group, question in asked:
        lines = _where(group.lines | also.get(group.name, frozenset()), place)
        _ask_once(result.questions, lines, question)
    return [
        (replace(claim, lines=(claim.lines or group.lines) | also.get(group.name, frozenset())), group, how)
        for claim, group, how in kept
    ]


def _followed(name: str, outcome: Settled) -> tuple[str, Conclusion | None]:
    """Where a chain of repeats ends, and what was concluded there. Nothing, when it runs in a circle or into a gap."""
    seen: set[str] = set()
    made = outcome.made.get(name)
    while made is not None and made.same_as:
        seen.add(name)
        name = made.same_as
        made = None if name in seen else outcome.made.get(name)
    return name, made


def _ask_once(questions: list[dict[str, str]], lines: str, question: str) -> None:
    """The author is not asked the same thing twice because several readers stumbled over it."""
    for earlier in questions:
        if plain(earlier["question"]) == plain(question):
            earlier["lines"] = compact(cited(earlier["lines"]) | cited(lines))
            return
    questions.append({"lines": lines, "question": question})


def _atom(number: int, claim: Claim, group: Group, how: str, sort_: Sorted, place: dict[int, Unit], raw: bytes) -> Atom:
    first, last = _longest_run(claim.lines)
    start, end = place[first].byte_start, place[last].byte_end
    return Atom(
        number=number, strength=claim.strength, when=claim.when, then=claim.then, other_reading=claim.other,
        lines=_where(claim.lines, place),
        line_start=place[first].line, line_end=place[last].line, byte_start=start, byte_end=end,
        quote=raw[start:end].decode("utf-8"), readings=tuple(sorted(set(group.ways))), settled_by=how,
        kinds=sort_.kinds, checks=sort_.checks, part=sort_.part,
    )


def _where(numbers: frozenset[int], place: dict[int, Unit]) -> str:
    return compact({place[number].line for number in numbers})


def _longest_run(numbers: frozenset[int]) -> tuple[int, int]:
    """The longest stretch of neighbouring lines, the earliest when several are as long."""
    runs: list[list[int]] = []
    for number in sorted(numbers):
        if runs and number == runs[-1][1] + 1:
            runs[-1][1] = number
        else:
            runs.append([number, number])
    first, last = max(runs, key=lambda run: run[1] - run[0])
    return first, last

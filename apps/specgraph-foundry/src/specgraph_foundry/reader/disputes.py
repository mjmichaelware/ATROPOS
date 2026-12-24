"""Two demands that cannot both be met, and who may say which one stands.

Only the author may. Often they already did, in a line that says what goes before
what. Such a line is looked for in the whole text by both seats, and it counts only
when both name the same demand and point at a line that is there. Everything else
goes back to the author as a question. Nobody here decides in their place.
"""

from __future__ import annotations

from dataclasses import dataclass, field

from . import prompts
from .judging import hold
from .passages import Passage
from .questions import READER, WITNESS, Answers, gather
from .replies import named, rows
from .sorting import Link, line
from .judging import Claim

NOTHING, BOTH = "NONE", "BOTH"


@dataclass(frozen=True, slots=True)
class Ruling:
    """What one seat found in one passage: the demand that stands, by which line; or nothing; or no dispute at all."""

    stands: int = 0
    by_line: int = 0
    both: bool = False


@dataclass(slots=True)
class Settlement:
    overruled: dict[int, tuple[int, frozenset[int]]] = field(default_factory=dict)
    """The demand that fell, the one that stands in its place, and the numbers of the lines that say so."""
    open: list[Link] = field(default_factory=list)
    dismissed: list[Link] = field(default_factory=list)
    left: list[str] = field(default_factory=list)
    spent: list[str] = field(default_factory=list)


def settle_disputes(links: list[Link], claims: dict[int, Claim], passages: list[Passage], answers: Answers) -> Settlement:
    disputes = {f"D{n}": found for n, found in enumerate((one for one in links if one.kind == "CONFLICTS"), 1)}
    result = Settlement()
    if not disputes:
        return result
    jobs = [(seat, passage) for passage in passages for seat in (READER, WITNESS)]

    def bench(seat: str, passage: Passage):
        def shown(batch: list[str]) -> str:
            return "\n\n".join(
                f"{name}\n{line(disputes[name].first, claims[disputes[name].first])}\n"
                f"{line(disputes[name].second, claims[disputes[name].second])}" for name in batch
            )
        return hold(
            seat, list(disputes), str,
            lambda batch, refused: prompts.which_stands(passage.numbered(), shown(batch), refused),
            lambda reply, batch: _rulings(reply, batch, disputes, passage), answers,
        )

    said: dict[str, dict[str, list[Ruling]]] = {name: {READER: [], WITNESS: []} for name in disputes}
    for (seat, passage), one in zip(jobs, gather([lambda job=job: bench(*job) for job in jobs])):
        result.spent += one.spent
        result.left += [f"{passage.name} dispute {name}" for name in one.left]
        for name, ruling in one.made.items():
            said[name][seat].append(ruling)
    for name, found in disputes.items():
        _conclude(found, said[name], result)
    _undo_circles(disputes, result)
    return result


def question_for(found: Link, claims: dict[int, Claim]) -> str:
    first, second = (line(n, claims[n]).split(". ", 1)[1] for n in (found.first, found.second))
    return f"These cannot both be met, and nothing written here says which one goes first. Which one stands? A: {first} | B: {second}"


def _rulings(reply: str, batch: list[str], disputes: dict[str, Link], passage: Passage) -> dict[str, Ruling]:
    made: dict[str, Ruling] = {}
    for row in rows(reply):
        name = row[1].strip(".: ").upper() if len(row) > 2 and named(row[0], ("R",)) else ""
        if name not in batch or name in made:
            continue
        nothing = named(row[2], (NOTHING, BOTH))
        if nothing:
            made[name] = Ruling(both=nothing == BOTH)
            continue
        stands, by = row[2].strip("."), row[3].strip(".") if len(row) > 3 else ""
        if stands.isdigit() and by.isdigit():
            if int(stands) in (disputes[name].first, disputes[name].second) and int(by) in passage.lines:
                made[name] = Ruling(int(stands), int(by))
    return made


def _conclude(found: Link, said: dict[str, list[Ruling]], result: Settlement) -> None:
    named_by = {seat: {ruling.stands for ruling in rulings if ruling.stands} for seat, rulings in said.items()}
    if named_by[READER] == named_by[WITNESS] and len(named_by[READER]) == 1:
        stands, = named_by[READER]
        falls = found.second if stands == found.first else found.first
        by = frozenset(ruling.by_line for rulings in said.values() for ruling in rulings if ruling.stands)
        result.overruled.setdefault(falls, (stands, by))
    elif not any(named_by.values()) and all(any(ruling.both for ruling in rulings) for rulings in said.values()):
        result.dismissed.append(found)
    else:
        result.open.append(found)


def _undo_circles(disputes: dict[str, Link], result: Settlement) -> None:
    """Where every demand of a circle falls to the next, the rules contradict each other too, and none of them decides."""
    circle: set[int] = set()
    for start in result.overruled:
        here, seen = start, set()
        while here in result.overruled and here not in seen:
            seen.add(here)
            here = result.overruled[here][0]
        if here == start:
            circle |= seen
    for number in circle:
        stands, _ = result.overruled.pop(number)
        result.open += [found for found in disputes.values() if {found.first, found.second} == {number, stands}]


__all__ = ["Settlement", "question_for", "settle_disputes"]

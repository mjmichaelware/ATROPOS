"""Is it finished? What a document asks for, held against what was made.

The same two seats that read the document read what was made, without being
told what the other found. An atom counts as kept only when both, separately,
point at the words that do it, and code finds those words where they said.
Everything else is named: partly there, made to go against it, missing, or
not agreed on.

This works on anything made of files, whatever made it, this program included.
It says that something is there, not that it runs. Only running it shows that.
"""

from __future__ import annotations

from collections import Counter, defaultdict
from collections.abc import Iterable, Mapping
from dataclasses import asdict, dataclass, field
from pathlib import Path

from . import built_prompts
from .built import Part, files_in, map_of
from .judging import Bench, hold
from .passages import cited, compact, plain
from .pipeline import Atom, Reading
from .questions import READER, WITNESS, Answers, gather
from .reading import place
from .replies import named, rows

FILES_AT_ONCE = 30_000
LOOK_AT_ONCE = 40_000
SHORTEST_QUOTE = 8

KEPT, PART, BROKEN, NONE = "KEPT", "PART", "BROKEN", "NONE"
STATE = {KEPT: "kept", PART: "partly", BROKEN: "broken", NONE: "missing"}
UNCLEAR = "unclear"


@dataclass(frozen=True, slots=True)
class Seen:
    """What one seat found for one atom, with the words that show it."""

    verdict: str
    path: str = ""
    lines: str = ""
    words: str = ""
    note: str = ""


@dataclass(frozen=True, slots=True)
class Found:
    number: int
    document: str
    strength: str
    statement: str
    asked_on_lines: str
    state: str
    seen: tuple[Seen, ...] = ()
    why: str = ""


@dataclass(slots=True)
class Completion:
    found: list[Found] = field(default_factory=list)
    unasked: list[str] = field(default_factory=list)
    not_read: dict[str, str] = field(default_factory=dict)
    unmapped: list[str] = field(default_factory=list)
    questions: list[dict[str, str]] = field(default_factory=list)
    readers: list[str] = field(default_factory=list)
    witnesses: list[str] = field(default_factory=list)

    @property
    def complete(self) -> bool:
        """Everything that must or should be there is, and the document leaves nothing open. A may is a permission."""
        return bool(self.found) and not self.questions and all(
            item.state == STATE[KEPT] for item in self.found if item.strength != "may"
        )

    @property
    def independent(self) -> bool:
        return not set(self.readers) & set(self.witnesses)

    def to_dict(self) -> dict[str, object]:
        states = Counter(item.state for item in self.found)
        return {
            "complete": self.complete,
            "means": "found in what was made, by both readers, with the words that show it; not proof that it runs",
            "atoms": len(self.found),
            "states": {state: states[state] for state in (*STATE.values(), UNCLEAR)},
            "independent": self.independent,
            **asdict(self),
        }


def check(readings: Mapping[str, Reading], folder: Path, answers: Answers, without: Iterable[Path] = ()) -> Completion:
    """Hold what the named documents ask for against a folder. Raises `Needs` while questions are open."""
    built = files_in(folder, [*without, *([answers.folder] if answers.folder else [])])
    answers.authors.clear()
    asked = [(name, atom) for name, reading in readings.items()
             for atom in reading.atoms if atom.number not in reading.disputed]
    result = Completion(not_read=built.not_read, questions=[
        {"document": name, **question} for name, reading in readings.items() for question in reading.questions
    ])
    does, map_bench = map_of(built.parts, answers)
    result.unmapped = map_bench.left
    atoms = {number: atom for number, (_, atom) in enumerate(asked, 1)}
    where, lost, spent = _where_to_look(atoms, built.parts, does, answers)
    sights, spent_looking = _look(atoms, where, answers)
    answers.forget([*map_bench.spent, *spent, *spent_looking])
    result.found = [
        _found(number, asked[number - 1][0], atom, sights[number], number in lost) for number, atom in atoms.items()
    ]
    used = {seen.path for item in result.found for seen in item.seen if seen.path}
    result.unasked = sorted({part.path for part in built.parts} - used)
    result.readers = sorted(answers.authors.get(READER, ()))
    result.witnesses = sorted(answers.authors.get(WITNESS, ()))
    return result


def _line(number: int, atom: Atom) -> str:
    return f"{number}. {atom.strength} ¦ {atom.when} ¦ {atom.then}"


def _packed(items: Iterable, size, limit: int) -> list[list]:
    packs: list[list] = []
    full = 0
    for item in items:
        if not packs or full + size(item) > limit:
            packs.append([])
            full = 0
        packs[-1].append(item)
        full += size(item)
    return packs


def _where_to_look(atoms: dict[int, Atom], parts: tuple[Part, ...], does: dict[str, str],
                   answers: Answers) -> tuple[dict[int, tuple[Part, ...]], set[int], list[str]]:
    """For each atom the parts either seat would open, and the atoms somebody gave no usable answer about."""
    packs = _packed(parts, lambda part: len(part.name) + len(does[part.name]) + 8, FILES_AT_ONCE)

    def bench(seat: str, pack: list[Part]) -> Bench:
        listed = "\n".join(f"{n}. {part.name}: {does[part.name]}" for n, part in enumerate(pack, 1))
        return hold(
            seat, list(atoms), str,
            lambda batch, refused: built_prompts.where_to_look("\n".join(_line(n, atoms[n]) for n in batch), listed, refused),
            lambda reply, batch: _named_parts(reply, batch, pack), answers,
        )

    jobs = [(seat, pack) for pack in packs for seat in (READER, WITNESS)]
    named_by: dict[int, Counter] = defaultdict(Counter)
    lost: set[int] = set()
    spent: list[str] = []
    for one in gather([lambda job=job: bench(*job) for job in jobs]):
        spent += one.spent
        lost |= {int(number) for number in one.left}
        for number, chosen in one.made.items():
            named_by[int(number)].update(chosen)
    by_name = {part.name: part for part in parts}
    order = {name: position for position, name in enumerate(by_name)}
    where = {
        number: tuple(by_name[name] for name in sorted(names, key=lambda name: (-names[name], order[name])))
        for number, names in named_by.items()
    }
    return {number: where.get(number, ()) for number in atoms}, lost, spent


def _named_parts(reply: str, batch: list[int], pack: list[Part]) -> dict[str, list[str]]:
    made: dict[str, list[str]] = {}
    for row in rows(reply):
        number = row[1].strip(".") if len(row) > 2 else ""
        if named(row[0], ("C",)) is None or not number.isdigit() or int(number) not in batch or number in made:
            continue
        if named(row[2], ("NONE",)):
            made[number] = []
            continue
        try:
            chosen = sorted(cited(row[2]))
        except ValueError:
            continue
        if chosen and chosen[0] >= 1 and chosen[-1] <= len(pack):
            made[number] = [pack[n - 1].name for n in chosen]
    return made


def _look(atoms: dict[int, Atom], where: dict[int, tuple[Part, ...]],
          answers: Answers) -> tuple[dict[int, dict[str, list[Seen]]], list[str]]:
    """What each seat saw for each atom, in everything either of them wanted opened."""
    alike: dict[tuple[str, ...], list[int]] = defaultdict(list)
    for number, parts in where.items():
        if parts:
            alike[tuple(sorted(part.name for part in parts))].append(number)
    jobs = [
        (seat, numbers, pack)
        for numbers in alike.values()
        for pack in _packed(where[numbers[0]], lambda part: part.size, LOOK_AT_ONCE)
        for seat in (READER, WITNESS)
    ]

    def bench(seat: str, numbers: list[int], pack: list[Part]) -> Bench:
        shown = "\n\n".join(part.shown(n) for n, part in enumerate(pack, 1))
        return hold(
            seat, numbers, str,
            lambda batch, refused: built_prompts.is_it_there("\n".join(_line(n, atoms[n]) for n in batch), shown, refused),
            lambda reply, batch: _verdicts(reply, batch, pack), answers,
        )

    sights: dict[int, dict[str, list[Seen]]] = {number: {READER: [], WITNESS: []} for number in atoms}
    spent: list[str] = []
    for (seat, numbers, _), one in zip(jobs, gather([lambda job=job: bench(*job) for job in jobs])):
        spent += one.spent
        for number in numbers:
            sights[number][seat].append(one.made.get(str(number), Seen(UNCLEAR)))
    return sights, spent


def _verdicts(reply: str, batch: list[int], pack: list[Part]) -> dict[str, Seen]:
    made: dict[str, Seen] = {}
    for row in rows(reply):
        number = row[1].strip(".") if len(row) > 3 else ""
        if named(row[0], ("V",)) is None or not number.isdigit() or int(number) not in batch or number in made:
            continue
        seen = _seen(row[2:], pack)
        if seen:
            made[number] = seen
    return made


def _seen(fields: list[str], pack: list[Part]) -> Seen | None:
    """A verdict that holds up: the words it quotes are in the file and near the lines it names."""
    verdict = named(fields[0], (KEPT, PART, BROKEN, NONE))
    if verdict == NONE:
        return Seen(NONE, note=fields[1]) if fields[1] else None
    if verdict is None or len(fields) < (4 if verdict == KEPT else 5) or not all(fields[:4]):
        return None
    if not fields[1].isdigit() or not 1 <= int(fields[1]) <= len(pack) or len(plain(fields[3])) < SHORTEST_QUOTE:
        return None
    part = pack[int(fields[1]) - 1]
    try:
        own = cited(fields[2]) & part.lines.keys()
    except ValueError:
        return None
    lines = place(fields[3], own, part.lines) if own else None
    if lines is None or (verdict != KEPT and not fields[4]):
        return None
    return Seen(verdict, part.path, compact(set(lines)), fields[3], fields[4] if len(fields) > 4 else "")


def _found(number: int, document: str, atom: Atom, sights: dict[str, list[Seen]], lost: bool) -> Found:
    ours, theirs = (_strongest(sights[seat]) for seat in (READER, WITNESS))
    state, why = UNCLEAR, ""
    if UNCLEAR in (ours.verdict, theirs.verdict):
        why = "somebody gave no answer that holds up"
    elif ours.verdict != theirs.verdict:
        why = f"one says {STATE[ours.verdict]}, the other {STATE[theirs.verdict]}"
    elif lost and ours.verdict != KEPT:
        why = "somebody could not say where to look, so more may be hidden"
    else:
        state = STATE[ours.verdict]
    seen = tuple(sight for sight in (ours, theirs) if sight.verdict != UNCLEAR)
    return Found(number, document, atom.strength, atom.statement, atom.lines, state, seen, why)


def _strongest(sights: list[Seen]) -> Seen:
    """One verdict from several looks. Going against it anywhere outweighs keeping it somewhere."""
    if not sights:
        return Seen(NONE, note="no file seemed to have anything to do with it")
    for verdict in (BROKEN, KEPT, UNCLEAR, PART, NONE):
        for sight in sights:
            if sight.verdict == verdict:
                return sight
    return sights[0]

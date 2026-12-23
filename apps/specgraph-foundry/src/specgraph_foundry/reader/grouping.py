"""Putting the answers that rest on the same lines side by side. Code only lines them up; it never says what they mean."""

from __future__ import annotations

import hashlib
from collections import defaultdict
from dataclasses import dataclass

from .passages import compact
from .reading import Entry, Heard

SHARED_OF_SMALLER = 0.6
SHARED_OF_BOTH = 0.34


@dataclass(frozen=True, slots=True)
class Group:
    """Answers to judge together. `ways` holds, for each entry, which reading it came from."""

    name: str
    entries: tuple[Entry, ...]
    ways: tuple[str, ...]
    called_noise: bool = False

    @property
    def question(self) -> bool:
        return self.entries[0].kind == "U"

    @property
    def lines(self) -> frozenset[int]:
        return frozenset().union(*(entry.lines for entry in self.entries))

    def order(self, salt: str) -> list[int]:
        """An order for showing the answers that gives nothing away and differs for each judge."""
        def rank(index: int) -> str:
            return hashlib.sha256(f"{salt}|{self.name}|{index}|{self.entries[index].then}".encode()).hexdigest()
        return sorted(range(len(self.entries)), key=rank)

    def shown(self, salt: str) -> str:
        where = compact(set(self.lines))
        head = f"{self.name} lines {where}"
        if self.question:
            entry = self.entries[0]
            return f"{head} OPEN QUESTION: {entry.then} ¦ either: {entry.when} ¦ or: {entry.other}"
        rows = [head + (" (another reader called these lines noise)" if self.called_noise else "")]
        for number, index in enumerate(self.order(salt), 1):
            entry = self.entries[index]
            ordinary = f" [most would read it as: {entry.other}]" if entry.other else ""
            rows.append(f"  {number} {entry.strength} ¦ {entry.when} ¦ {entry.then}{ordinary}")
        return "\n".join(rows)


def groups_of(heard: list[Heard]) -> list[Group]:
    """Every statement in exactly one group, in the order of the text; open questions after them."""
    said = [(h.way, e) for h in heard for e in h.entries if e.kind in ("A", "X")]
    noise = {h.way: set().union(*(e.lines for e in h.entries if e.kind == "N"), set()) for h in heard}
    parent = list(range(len(said)))

    def root(index: int) -> int:
        while parent[index] != index:
            parent[index] = parent[parent[index]]
            index = parent[index]
        return index

    for i, (way, entry) in enumerate(said):
        for j in range(i):
            if way != said[j][0] and _same_place(entry.lines, said[j][1].lines):
                parent[root(i)] = root(j)
    together: dict[int, list[int]] = defaultdict(list)
    for index in range(len(said)):
        together[root(index)].append(index)
    ordered = sorted(together.values(), key=lambda members: min(min(said[m][1].lines) for m in members))
    result = []
    for members in ordered:
        ways = tuple(said[m][0] for m in members)
        lines = set().union(*(said[m][1].lines for m in members))
        ignored = any(lines <= noise[way] for way in noise if way not in ways)
        result.append(Group(f"G{len(result) + 1}", tuple(said[m][1] for m in members), ways, ignored))
    for h in heard:
        for entry in h.entries:
            if entry.kind == "U":
                result.append(Group(f"G{len(result) + 1}", (entry,), (h.way,)))
    return result


def _same_place(a: frozenset[int], b: frozenset[int]) -> bool:
    shared = len(a & b)
    return shared / min(len(a), len(b)) >= SHARED_OF_SMALLER and shared / len(a | b) >= SHARED_OF_BOTH

"""What each settled atom is about, and how atoms bear on each other.

Both used to be decided by shared words, which made "keep every record" and
"never lose what they wrote" strangers and "must delete" and "must not delete"
near twins. The lists below are the only vocabulary: closed, described by
meaning, and about any kind of thing that can be made.
"""

from __future__ import annotations

from collections import defaultdict
from dataclasses import dataclass

from . import prompts
from .judging import Bench, Claim, hold
from .questions import READER, WITNESS, Answers, Question, gather
from .reading import TURNS
from .replies import named, rows

KINDS = {
    "FUNCTIONAL_BEHAVIOR": "what it does for whoever uses it",
    "UI_UX": "what people see, touch or hear, and how it feels to use",
    "ACCESSIBILITY": "being usable whatever somebody's body or senses allow",
    "DATA": "what is kept, in what shape, for how long",
    "API": "how other things call it and what they get back",
    "INTEGRATION": "working together with something made elsewhere",
    "SECURITY": "who may do what, and keeping others out",
    "PRIVACY": "what is known about people and who gets to know it",
    "PERFORMANCE": "how fast, how much, at what cost",
    "RELIABILITY": "keeping on working when parts of it do not",
    "RECOVERY": "getting back to a good state after something went wrong",
    "OBSERVABILITY": "being able to see afterwards what happened and why",
    "PLATFORM": "where it has to run and what it may rely on there",
    "DEPLOYMENT": "how it is delivered, installed and brought up to date",
    "GOVERNANCE": "who decides, who approves, who may overrule",
    "ARCHITECTURE": "how it is divided up and which part may lean on which",
    "TESTABILITY": "how it is shown to work",
    "DOCUMENTATION": "what has to be written down for people",
    "COMPLIANCE": "rules set by law or by an outside body",
    "SAFETY": "not harming people or things",
}

CHECKS = {
    "UNIT_TEST": "try one part on its own",
    "INTEGRATION_TEST": "try several parts together",
    "CONTRACT_TEST": "check both sides of an exchange keep to what was agreed",
    "PROPERTY_TEST": "try many made-up cases against one rule",
    "STATIC_ANALYSIS": "examine how it is made without running it",
    "INSPECTION": "a person looks at it",
    "DEMONSTRATION": "show it being used",
    "BUILD_PROOF": "it can be put together at all",
    "RUNTIME_PROOF": "watch it while it runs",
    "VISUAL_COMPARISON": "compare how it looks with how it should look",
    "ACCESSIBILITY_SCAN": "try it with aids and limits people have",
    "SECURITY_SCAN": "try to break in or leak something",
    "PERFORMANCE_MEASUREMENT": "measure time, size or cost",
    "RECOVERY_TEST": "break it and see whether it comes back",
    "MIGRATION_TEST": "move from the old to the new and compare",
    "SOURCE_TRACE": "follow it back to where it was asked for",
}

LINKS = ("NEEDS", "SAME", "REFINES", "CONFLICTS")
BLOCK = 40


@dataclass(frozen=True, slots=True)
class Sorted:
    kinds: tuple[str, ...] = ()
    checks: tuple[str, ...] = ()
    part: str = ""


@dataclass(frozen=True, slots=True)
class Link:
    """`first` bears on `second`. `seats` is how many of the two saw it."""

    first: int
    second: int
    kind: str
    why: str
    seats: int


def line(number: int, claim: Claim) -> str:
    return f"{number}. {claim.strength} ¦ {claim.when} ¦ {claim.then}"


def sort(claims: dict[int, Claim], answers: Answers) -> tuple[dict[int, Sorted], Bench]:
    """What each atom is about. One nobody could sort is left out, not guessed."""
    def ask(batch: list[int], refused: str) -> str:
        return prompts.sort("\n".join(line(n, claims[n]) for n in batch), KINDS, CHECKS, refused)

    bench = hold(READER, list(claims), str, ask, _sorted, answers)
    return {int(number): value for number, value in bench.made.items()}, bench


def _sorted(reply: str, batch: list[int]) -> dict[int, Sorted]:
    made: dict[int, Sorted] = {}
    for row in rows(reply):
        if len(row) < 4 or named(row[0], ("S",)) is None or not row[1].strip(".").isdigit():
            continue
        number = int(row[1].strip("."))
        kinds = _chosen(row[2], tuple(KINDS), 3)
        checks = _chosen(row[3], tuple(CHECKS), 2)
        if number in batch and number not in made and kinds and checks:
            part = row[4] if len(row) > 4 and row[4] not in ("-", "–") else ""
            made[number] = Sorted(kinds, checks, part[:80])
    return made


def _chosen(field: str, choices: tuple[str, ...], most: int) -> tuple[str, ...]:
    found = [named(value, choices) for value in field.split(",")]
    return tuple(dict.fromkeys(value for value in found if value))[:most]


def link(claims: dict[int, Claim], answers: Answers) -> tuple[list[Link], list[str], list[str]]:
    """Every pair of atoms put in front of both seats, block against block, so that distance hides nothing.

    Returns the links, the pairs of blocks somebody could not answer about, and the answers that led nowhere.
    """
    numbers = list(claims)
    blocks = [numbers[i:i + BLOCK] for i in range(0, len(numbers), BLOCK)]
    pairs = [(a, b) for i, a in enumerate(blocks) for b in blocks[i:]] if len(numbers) > 1 else []
    asked = [(seat, a, b) for a, b in pairs for seat in (READER, WITNESS)]
    replies = gather([lambda job=job: _linked(*job, claims, answers) for job in asked])
    seen: dict[tuple[int, int, str], dict[str, str]] = defaultdict(dict)
    spent: list[str] = []
    unlinked: list[str] = []
    for (seat, a, b), (found, led_nowhere) in zip(asked, replies):
        spent += led_nowhere
        if led_nowhere:
            unlinked.append(f"atoms {a[0]}-{a[-1]} with {b[0]}-{b[-1]} by the {seat}")
        for (first, second, kind), why in found.items():
            seen[first, second, kind].setdefault(seat, why)
    return [
        Link(first, second, kind, next(iter(why.values())), len(why))
        for (first, second, kind), why in sorted(seen.items())
    ], unlinked, spent


def _linked(seat: str, first: list[int], second: list[int], claims: dict[int, Claim],
            answers: Answers) -> tuple[dict[tuple[int, int, str], str], list[str]]:
    lists = [
        "\n".join(line(n, claims[n]) for n in numbers) for numbers in (first, second)
    ]
    asked: list[str] = []
    for turn in range(TURNS):
        note = prompts.again(f"no line of it followed the answer form (try {turn + 1})") if turn else ""
        question = Question(seat, prompts.link(*lists) + note)
        found = _links(answers.ask(question), {*first, *second})
        asked.append(question.key)
        if found is not None:
            return found, []
    return {}, asked


def _links(reply: str, known: set[int]) -> dict[tuple[int, int, str], str] | None:
    """The links a reply names, an empty answer when it says there are none, or None when it says nothing usable."""
    found: dict[tuple[int, int, str], str] = {}
    none = False
    for row in rows(reply):
        if named(row[0], ("L",)) is None:
            continue
        if named(row[1], ("NONE",)):
            none = True
            continue
        kind = named(row[2], LINKS) if len(row) > 3 else None
        ends = [int(v) if v.isdigit() else 0 for v in (row[1].strip("."), row[3].strip("."))] if kind else []
        if kind and ends[0] != ends[1] and set(ends) <= known:
            if kind in ("SAME", "CONFLICTS"):
                ends.sort()
            found.setdefault((ends[0], ends[1], kind), row[4] if len(row) > 4 else "")
    return found if found or none else None

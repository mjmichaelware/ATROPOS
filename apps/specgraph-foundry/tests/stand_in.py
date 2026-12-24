"""A stand-in for the model, for tests only.

It understands nothing. It looks up what a line means in a table the test gives
it and answers in the form that was asked for, so that a test can say exactly
what the model said and check what the code around it did. Methods can be
overridden to make it lie, skip, chatter or change its mind.
"""

from __future__ import annotations

import re
import sys
from collections.abc import Callable
from pathlib import Path

if __name__ == "__main__":
    sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "src"))

from specgraph_foundry.reader.slot import Seats  # noqa: E402
from specgraph_foundry.reader.sorting import KINDS  # noqa: E402

Meaning = tuple[str, str, str]  # strength, when, then


class StandIn:
    def __init__(self, means: Callable[[str], Meaning | None], name: str = "stand-in",
                 kinds: Callable[[str], str] | None = None,
                 links: Callable[[str, str], str] = lambda a, b: "",
                 stands: Callable[[dict[str, str], str, str], str] = lambda lines, a, b: "NONE"):
        self.stands = stands
        self.means, self.name, self.kinds, self.links = means, name, kinds or kind_named_in, links
        self.asked: list[str] = []

    def ask(self, prompt: str) -> str:
        self.asked.append(prompt)
        head = prompt.split("\n", 1)[0]
        if head.startswith("Read a text"):
            text = prompt.split("\nTHE TEXT\n", 1)[1].split("\nAnother pass", 1)[0]
            return self.read(dict(re.findall(r"^(\d+)\t(.*)$", text, re.M)), prompt)
        if head.startswith("Several people"):
            return self.judge(prompt.split("\nTHE ANSWERS\n", 1)[1])
        if head.startswith("Two judges"):
            return self.settle(re.findall(r"^(G\d+) lines", prompt.split("\nTHE CASES\n", 1)[1], re.M))
        if head.startswith("Below are things"):
            return self.sort(re.findall(r"^(\d+)\. (.*)$", prompt.split("\nTHE LIST\n", 1)[1], re.M))
        if head.startswith("Below are two lists"):
            first, second = prompt.split("\nFIRST LIST\n", 1)[1].split("\nSECOND LIST\n", 1)
            return self.link(*(re.findall(r"^(\d+)\. (.*)$", part, re.M) for part in (first, second)))
        if head.startswith("Below is a text, and pairs"):
            text, pairs = prompt.split("\nTHE TEXT\n", 1)[1].split("\n\nTHE PAIRS\n", 1)
            lines = dict(re.findall(r"^(\d+)\t(.*)$", text, re.M))
            return "\n".join(f"R ¦ {pair} ¦ {self.stands(lines, a, b)}"
                             for pair, a, b in re.findall(r"^(D\d+)\n(\d+\. .*)\n(\d+\. .*)$", pairs, re.M))
        if head.startswith("Below are parts of something"):
            return self.describe(files_in(prompt.split("\nTHE FILES\n", 1)[1]))
        if head.startswith("Below is a list of things"):
            atoms, files = prompt.split("\nWHAT MUST BE TRUE\n", 1)[1].split("\n\nTHE FILES\n", 1)
            return self.locate(numbered(atoms), numbered(files))
        if head.startswith("Something was asked for"):
            atoms, files = prompt.split("\nWHAT MUST BE TRUE\n", 1)[1].split("\n\nTHE FILES (", 1)
            return "\n".join(self.look(n, text, files_in(files)) for n, text in numbered(atoms))
        raise AssertionError(f"the stand-in does not know this question: {head[:80]}")

    def read(self, lines: dict[str, str], prompt: str) -> str:
        return "\n".join(self.entry(number, text) for number, text in lines.items())

    def entry(self, number: str, text: str) -> str:
        meaning = self.means(text)
        if meaning is None:
            return f"N ¦ {number} ¦ nothing asked"
        strength, when, then = meaning
        return f"A ¦ {number} ¦ {strength} ¦ {anchor(text)} ¦ {when} ¦ {then}"

    def judge(self, groups: str) -> str:
        verdicts = []
        for block in re.split(r"^(?=G\d+ lines)", groups, flags=re.M):
            if not block.strip():
                continue
            name = block.split(" ", 1)[0]
            if "OPEN QUESTION:" in block:
                verdicts.append(f"{name} ¦ OPEN ¦ {block.split('OPEN QUESTION:', 1)[1].split('¦')[0].strip()}?")
                continue
            first: dict[str, str] = {}
            for number, said in re.findall(r"^  (\d+) (.*)$", block, re.M):
                first.setdefault(said, number)
            picks = " ¦ ".join(first.values())
            verdicts.append(f"{name} ¦ {'SAME' if len(first) == 1 else 'TWO'} ¦ {picks}")
        return "\n".join(verdicts)

    def settle(self, cases: list[str]) -> str:
        return "\n".join(f"{case} ¦ SAME ¦ P" for case in cases)

    def sort(self, atoms: list[tuple[str, str]]) -> str:
        return "\n".join(f"S ¦ {n} ¦ {self.kinds(text)} ¦ INSPECTION ¦ -" for n, text in atoms)

    def link(self, first: list[tuple[str, str]], second: list[tuple[str, str]]) -> str:
        found = [f"L ¦ {a} ¦ {kind} ¦ {b} ¦ so said the table"
                 for a, x in first for b, y in second if a != b and (kind := self.links(x, y))]
        return "\n".join(found) or "L ¦ NONE"


    def describe(self, files: dict[int, dict[int, str]]) -> str:
        return "\n".join(f"F ¦ {n} ¦ {' '.join(lines.values())[:120].replace('¦', ' ')}" for n, lines in files.items())

    def locate(self, atoms: list[tuple[str, str]], files: list[tuple[str, str]]) -> str:
        return "\n".join(f"C ¦ {n} ¦ {', '.join(number for number, _ in files)}" for n, _ in atoms)

    def look(self, number: str, atom: str, files: dict[int, dict[int, str]]) -> str:
        """The verdict on one atom. A stand-in that has not been told what to see sees nothing."""
        return f"V ¦ {number} ¦ NONE ¦ was not told to see anything"


def numbered(text: str) -> list[tuple[str, str]]:
    return re.findall(r"^(\d+)\. (.*)$", text, re.M)


def files_in(text: str) -> dict[int, dict[int, str]]:
    """The files a prompt shows: number of the file, then its lines by number."""
    found: dict[int, dict[int, str]] = {}
    for block in re.split(r"^(?==== file \d+: )", text, flags=re.M):
        head = re.match(r"=== file (\d+): ", block)
        if head:
            found[int(head[1])] = {int(n): line for n, line in re.findall(r"^(\d+)\t(.*)$", block, re.M)}
    return found


def anchor(text: str) -> str:
    """The first few words of a line, copied exactly."""
    return " ".join(text.split()[:6])


def takes_every_must(text: str) -> Meaning | None:
    """For tests about what happens *after* reading, whose documents say "must" wherever they ask for something."""
    word = re.search(r"\b(must|shall|should|may)\b", text, re.I)
    if word is None:
        return None
    strength = {"shall": "must"}.get(word[1].lower(), word[1].lower())
    return strength, "always", re.sub(r"^\s*(?:[-*]|\d+[.)])\s+", "", text)


def kind_named_in(text: str) -> str:
    """The first of the kinds a line names in capitals, for tests that need an atom of one kind."""
    return next((word for word in re.findall(r"[A-Z_]{3,}", text) if word in KINDS), "FUNCTIONAL_BEHAVIOR")


class SeesTheWords(StandIn):
    """Counts something as made when a line of the files repeats the words that asked for it."""

    def look(self, number: str, atom: str, files: dict[int, dict[int, str]]) -> str:
        for n, lines in files.items():
            for line, text in lines.items():
                words = anchor(text.lstrip("# "))
                if len(words.split()) > 2 and words in atom:
                    return f"V ¦ {number} ¦ KEPT ¦ {n} ¦ {line} ¦ {words}"
        return super().look(number, atom, files)


def seats(*people: StandIn) -> Seats:
    """A reader and, when two are given, a different witness."""
    return Seats(*people)


if __name__ == "__main__":
    print(SeesTheWords(takes_every_must).ask(sys.stdin.read()))

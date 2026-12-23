"""What was made, as files somebody can read, and what each of them really does.

A file is taken for what it holds, not for the ending of its name, so any
language and any kind of project will do. What cannot be read is listed with
the reason. Keys and passwords are taken out before anybody is shown a file.
"""

from __future__ import annotations

import re
import subprocess
from collections.abc import Iterable
from dataclasses import dataclass
from pathlib import Path

from . import built_prompts
from .judging import Bench, hold
from .questions import READER, Answers, gather
from .replies import named, rows

PART_CHARACTERS = 20_000
MAP_AT_ONCE = 24_000
LONGEST_FILE = 400_000
LONGEST_LINE = 4_000

_HOLDS_SECRETS = re.compile(
    r"(^|/)(\.env(\..+)?|\.netrc|\.npmrc|\.pypirc|id_[a-z0-9]+|credentials[^/]*|secrets?\.[^/]+|[^/]+\.(pem|key|p12|pfx|jks|keystore))$",
    re.I,
)
_EXAMPLE = re.compile(r"\.(example|sample|template|dist)$", re.I)
_KEYS = re.compile(
    r"eyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]*"
    r"|\b(?:sk|pk|rk)[-_](?:[A-Za-z0-9]+[-_])*[A-Za-z0-9]{20,}"
    r"|\b(?:ghp|gho|ghu|ghs|ghr|github_pat|glpat|hf|xox[a-z]|gsk)[-_][A-Za-z0-9_-]{16,}"
    r"|\bAIza[A-Za-z0-9_-]{30,}|\bAKIA[A-Z0-9]{16}\b"
    r"|-----BEGIN [A-Z ]*PRIVATE KEY-----.*?-----END [A-Z ]*PRIVATE KEY-----",
    re.S,
)
TAKEN_OUT = "<a key was here>"


@dataclass(frozen=True, slots=True)
class Part:
    """A file, or a stretch of a long one."""

    path: str
    lines: dict[int, str]
    nth: int = 1
    of: int = 1

    @property
    def name(self) -> str:
        return self.path if self.of == 1 else f"{self.path} (part {self.nth} of {self.of})"

    @property
    def size(self) -> int:
        return sum(len(text) + 6 for text in self.lines.values())

    def shown(self, number: int) -> str:
        return f"=== file {number}: {self.name}\n" + "\n".join(f"{n}\t{text}" for n, text in self.lines.items())


@dataclass(frozen=True, slots=True)
class Built:
    parts: tuple[Part, ...]
    not_read: dict[str, str]


def files_in(folder: Path, without: Iterable[Path] = ()) -> Built:
    """Every readable file, except the documents that ask for it: a wish is not its own fulfilment."""
    folder = folder.resolve()
    if not folder.is_dir():
        raise FileNotFoundError(f"there is no folder {folder}")
    left_out = {Path(path).resolve() for path in without}
    wishes = {path.read_bytes() for path in left_out if path.is_file()}
    parts: list[Part] = []
    not_read: dict[str, str] = {}
    for path in _paths(folder):
        file = folder / path
        if file.is_symlink() or not file.is_file() or left_out & {file.resolve(), *file.resolve().parents}:
            continue
        reason, text = _text(path, file)
        if text.encode("utf-8") in wishes and text:
            continue
        if reason:
            not_read[path] = reason
        elif text.strip():
            parts += _split(path, _KEYS.sub(_same_lines, text))
    return Built(tuple(parts), not_read)


def _paths(folder: Path) -> list[str]:
    """What the project counts as its own, or, where it keeps no such record, everything not hidden."""
    try:
        listed = subprocess.run(
            ["git", "ls-files", "-z", "--cached", "--others", "--exclude-standard"],
            cwd=folder, capture_output=True, check=True, timeout=60,
        ).stdout.decode("utf-8", "surrogateescape")
        return sorted({path for path in listed.split("\0") if path})
    except (OSError, subprocess.SubprocessError):
        return sorted(
            path.relative_to(folder).as_posix() for path in folder.rglob("*")
            if not any(part.startswith(".") for part in path.relative_to(folder).parts)
        )


def _text(path: str, file: Path) -> tuple[str, str]:
    """The reason a file is not read, or its text."""
    if _HOLDS_SECRETS.search(path) and not _EXAMPLE.search(path):
        return "it may hold keys or passwords", ""
    if file.stat().st_size > LONGEST_FILE * 4:
        return "it is too long", ""
    raw = file.read_bytes()
    if b"\0" in raw:
        return "it is not text", ""
    try:
        text = raw.decode("utf-8")
    except UnicodeDecodeError:
        return "it is not text", ""
    if len(text) > LONGEST_FILE:
        return "it is too long", ""
    if any(len(line) > LONGEST_LINE for line in text.splitlines()):
        return "its lines are too long to have been written by hand", ""
    return "", text


def _same_lines(found: re.Match[str]) -> str:
    return TAKEN_OUT + "\n" * found[0].count("\n")


def _split(path: str, text: str) -> list[Part]:
    cuts: list[dict[int, str]] = [{}]
    size = 0
    for number, line in enumerate(text.splitlines(), 1):
        if not line.strip():
            continue
        if size + len(line) > PART_CHARACTERS and cuts[-1]:
            cuts.append({})
            size = 0
        cuts[-1][number] = line
        size += len(line) + 6
    return [Part(path, lines, nth, len(cuts)) for nth, lines in enumerate(cuts, 1)]


def map_of(parts: tuple[Part, ...], answers: Answers) -> tuple[dict[str, str], Bench]:
    """What each part really makes happen. Asked folder by folder, so that a change in one leaves the others alone."""
    batches: list[list[Part]] = []
    for part in parts:
        last = batches[-1] if batches else []
        same_folder = last and Path(last[-1].path).parent == Path(part.path).parent
        if same_folder and sum(p.size for p in last) + part.size <= MAP_AT_ONCE:
            last.append(part)
        else:
            batches.append([part])
    benches = gather([
        lambda batch=batch: hold(READER, batch, lambda part: part.name, _ask, _does, answers) for batch in batches
    ])
    whole = Bench()
    for bench in benches:
        whole.made.update(bench.made)
        whole.left += bench.left
        whole.spent += bench.spent
    return {part.name: whole.made.get(part.name, "nobody could say what this does") for part in parts}, whole


def _ask(batch: list[Part], refused: str) -> str:
    return built_prompts.what_it_does("\n\n".join(p.shown(n) for n, p in enumerate(batch, 1)), refused)


def _does(reply: str, batch: list[Part]) -> dict[str, str]:
    made: dict[str, list[str]] = {}
    for row in rows(reply):
        if named(row[0], ("F",)) is None or len(row) < 3 or not row[1].isdigit() or not row[2]:
            continue
        if 1 <= int(row[1]) <= len(batch):
            nothing = named(row[2], ("NOTHING",))
            said = f"makes nothing happen: {row[3] if len(row) > 3 else ''}" if nothing else row[2]
            made.setdefault(batch[int(row[1]) - 1].name, []).append(said)
    return {name: "; ".join(said[:3]) for name, said in made.items()}

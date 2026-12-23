"""Ids an author wrote down, such as `AB-012: title`, and the block each one opens.

An id is a name the author chose, not a sign that something is asked for. Only
a reading decides that; this finds which of the read atoms the name belongs to.
"""

import re
from typing import Dict, List, NamedTuple, Optional

_DECLARATION = re.compile(
    r"^(?P<id>[A-Z]{1,6}(?:-[A-Z]{1,6})*-(?:\d+(?:\.\d+)*[a-z]?|[a-z]))"
    r"\s*[\u00b7\u2022\u2013\u2014:\-]\s*(?P<title>\S.*)$"
)
_DECORATION = re.compile(r"^(?:[#>*+|\-\s]|\*\*|`)+")


class DeclaredBlock(NamedTuple):
    """From the line that declares an id to the line before the next one."""

    declared_id: str
    title: str
    line_start: int
    line_end: int
    text: str


def declared_atom_id(text: str) -> Optional[str]:
    """The id this line declares, or None when it declares none."""
    match = _match(text)
    return match.group("id") if match else None


def _match(line: str) -> Optional["re.Match[str]"]:
    return _DECLARATION.match(_DECORATION.sub("", line.strip()).replace("**", "").replace("`", ""))


def declared_blocks(text: str) -> List[DeclaredBlock]:
    lines = text.split("\n")
    starts = [(number, match) for number, line in enumerate(lines, 1) if (match := _match(line))]
    ends = [number - 1 for number, _ in starts[1:]] + [len(lines)]
    return [
        DeclaredBlock(match.group("id"), match.group("title"), start, end, "\n".join(lines[start - 1:end]))
        for (start, match), end in zip(starts, ends)
    ]


def first_blocks(blocks: List[DeclaredBlock]) -> Dict[str, DeclaredBlock]:
    """One block for each id. The first stays: a later one would silently repoint what already leans on it."""
    first: Dict[str, DeclaredBlock] = {}
    for block in blocks:
        first.setdefault(block.declared_id, block)
    return first

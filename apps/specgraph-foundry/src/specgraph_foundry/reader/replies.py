"""Taking a model's reply apart. A reply is lines of fields split by a broken bar; anything else is chatter."""

from __future__ import annotations

import re

BAR = "¦"


def rows(reply: str) -> list[list[str]]:
    """The fields of every line that has some. Bullets, code fences and bold marks are not part of an answer."""
    found = []
    for line in reply.replace("**", "").split("\n"):
        line = re.sub(r"^\s*(?:[-*>]\s+|`+)?", "", line).strip().strip("`").strip()
        if BAR not in line and line.count("|") >= 1:
            line = line.strip("|").replace("|", BAR)  # some models swap the separator
        if BAR in line:
            found.append([field.strip() for field in line.split(BAR)])
    return found


def named(value: str, choices: tuple[str, ...]) -> str | None:
    """The choice a field names, whatever its case or trailing punctuation."""
    cleaned = value.strip().strip(".:`'\"").casefold()
    return next((choice for choice in choices if choice.casefold() == cleaned), None)

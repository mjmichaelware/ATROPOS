"""How the CLI prints a result.

One function, shared by every command group. It lives outside :mod:`cli` because
cli imports the groups and the groups need this -- importing it back from cli
would be a cycle.
"""

from __future__ import annotations

import json
import sys

def output(value: object) -> None:
    print(
        json.dumps(
            value,
            indent=2,
            sort_keys=True,
        )
    )


def questions_left(left: int) -> None:
    """Shows on standard error that a long reading is moving, and how far it still has to go in this round."""
    end = "\r" if left and sys.stderr.isatty() else "\n"
    print(f"reading: {left} questions left in this round ", end=end, file=sys.stderr, flush=True)

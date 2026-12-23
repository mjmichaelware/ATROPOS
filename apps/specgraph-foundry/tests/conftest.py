"""Somebody has to sit in the reader's seat, and in a test nobody real does.

Every test gets the stand-in that takes each "must/should/may" sentence as
asked for, so tests of what happens *after* a document is read need no model.
Tests about reading itself put their own people in the seats, and tests about
an empty seat clear it.
"""

from __future__ import annotations

import sys
from pathlib import Path

import pytest

sys.path.insert(0, str(Path(__file__).parent))

from stand_in import StandIn, takes_every_must  # noqa: E402

from specgraph_foundry.reader import Seats, slot  # noqa: E402


@pytest.fixture(autouse=True)
def somebody_in_the_seat(monkeypatch, tmp_path):
    """The stand-in, as a command so that programs a test starts have it too, and direct inside the test itself."""
    command = f"{sys.executable} {Path(__file__).parent / 'stand_in.py'}"
    monkeypatch.setenv("SPECGRAPH_READER_COMMAND", command)
    monkeypatch.setenv("SPECGRAPH_READER_ANSWERS", str(tmp_path / "answers"))
    real = slot.model_from

    def model_from(environment, seat):
        if environment.get("SPECGRAPH_READER_COMMAND") == command and seat == "reader":
            return StandIn(takes_every_must)
        return real(environment, seat)

    monkeypatch.setattr(slot, "model_from", model_from)
    yield Seats

"""The two commands, run the way somebody types them."""

import json
import os
import subprocess
import sys
from pathlib import Path

import pytest
from fpdf import FPDF

from specgraph_foundry.cli_reading_commands import report, text_of
from specgraph_foundry.errors import SpecGraphError
from specgraph_foundry.reader import Answers, Seats

from .people import CHOIR, page
from .test_completion import DOOR, Inspector, hall, held  # noqa: F401  (hall is a fixture)

SRC = Path(__file__).resolve().parents[2] / "src"


def typed(folder, *words, **settings):
    environment = {**os.environ, "PYTHONPATH": str(SRC), "SPECGRAPH_DATABASE_PATH": str(folder / "db" / "s.sqlite3"), **settings}
    return subprocess.run([sys.executable, "-m", "specgraph_foundry.cli", *words], env=environment, cwd=folder,
                          capture_output=True, text=True, check=False)


def test_read_prints_what_the_document_asks_for(tmp_path):
    (tmp_path / "rules.txt").write_text("The bell must ring twice.\nIt rained.\n", encoding="utf-8")
    done = typed(tmp_path, "read", "rules.txt")
    assert done.returncode == 0, done.stderr
    assert [atom["quote"] for atom in json.loads(done.stdout)["atoms"]] == ["The bell must ring twice."]


def test_complete_says_what_is_missing_and_ends_with_its_own_exit_code(tmp_path):
    (tmp_path / "rules.txt").write_text("The bell must ring twice.\n", encoding="utf-8")
    (tmp_path / "bell.txt").write_text("ding\n", encoding="utf-8")
    done = typed(tmp_path, "complete", "rules.txt")
    assert done.returncode == 3, done.stderr
    assert "[missing] The bell must ring twice.  (rules.txt, line 1)" in done.stdout
    assert done.stdout.rstrip().endswith("Not finished.")


def test_with_nobody_set_up_it_refuses_and_says_how_to_set_it_up(tmp_path):
    (tmp_path / "rules.txt").write_text("The bell must ring twice.\n", encoding="utf-8")
    done = typed(tmp_path, "read", "rules.txt", SPECGRAPH_READER_COMMAND="")
    assert done.returncode == 1 and not done.stdout
    assert "SPECGRAPH_READER_URL" in done.stderr and "Nothing was guessed" in done.stderr


def test_the_report_shows_where_and_what_is_left(hall):  # noqa: F811
    (hall / "rota.txt").unlink()
    told = report(held(hall, Inspector("a"), Inspector("b")))
    assert "[missing] nothing blocks the view from the front row to the conductor  (rules, line 1)" in told
    words = " ".join(DOOR.split()[1:7])
    assert f"door.txt:1  {words}" in told
    assert "2 of 3 found, 0 partly, 1 missing" in told and told.endswith("Not finished.")


@pytest.mark.parametrize("kind", ["pdf", "html", "txt with a mark at the start"])
def test_a_document_is_read_from_whatever_file_it_came_in(tmp_path, kind):
    path = tmp_path / f"rules.{kind[:4].strip()}"
    if kind == "pdf":
        pdf = FPDF()
        pdf.add_page()
        pdf.set_font("Helvetica", size=12)
        for line in CHOIR:
            pdf.cell(0, 10, line, new_x="LMARGIN", new_y="NEXT")
        pdf.output(str(path))
    elif kind == "html":
        path.write_text("<html><body>" + "".join(f"<p>{line}</p>" for line in CHOIR) + "</body></html>", encoding="utf-8")
    else:
        path.write_text(page(*CHOIR), encoding="utf-8-sig")
    reading = Seats(Inspector()).read(text_of(path), Answers())
    assert [atom.quote for atom in reading.atoms] == list(CHOIR)


def test_a_picture_is_not_a_document(tmp_path):
    (tmp_path / "photo.txt").write_bytes(b"\x89PNG\r\n\x1a\n\xff\xfe\xff")
    with pytest.raises(SpecGraphError, match="not text"):
        text_of(tmp_path / "photo.txt")

"""Is it finished? The document asks, the folder answers, and nobody's word is taken for it.

The things built here are a choir's rules and a ferry's gate, in whatever form
they came. Nothing in the check may care what kind of thing it is.
"""

import subprocess

import pytest

from specgraph_foundry.reader import Answers, NoAnswer, Seats, built
from specgraph_foundry.reader.completion import check
from stand_in import StandIn

from .people import CHOIR, page

DOOR = "Latecomers: stay outside until the last chord has faded."
SEES = {
    "nothing blocks the view": ("rota.txt", "Tall singers go to the back row"),
    "stays at the door": ("door.txt", "stay outside until the last chord"),
    "the door is open": ("door.txt", "July and August the door stands open"),
}


class Inspector(StandIn):
    """Finds each thing by looking for the words the table says would show it."""

    def __init__(self, name="inspector", sees=SEES, means=CHOIR.get, **more):
        super().__init__(means, name, **more)
        self.sees = sees

    def look(self, number, atom, files):
        for key, (_, words) in self.sees.items():
            if key in atom:
                for n, lines in files.items():
                    for line, text in lines.items():
                        if words in text:
                            return f"V ¦ {number} ¦ KEPT ¦ {n} ¦ {line} ¦ {words}"
        return f"V ¦ {number} ¦ NONE ¦ looked for the rule"


@pytest.fixture
def hall(tmp_path):
    """A finished choir: everything the document asks for is there."""
    folder = tmp_path / "hall"
    folder.mkdir()
    (folder / "rota.txt").write_text("Rota\n\nTall singers go to the back row, short ones to the front.\n", encoding="utf-8")
    (folder / "door.txt").write_text(f"{DOOR}\nJuly and August the door stands open.\n", encoding="utf-8")
    return folder


def held(folder, *people, text=page(*CHOIR), without=(), answers=None):
    seats, answers = Seats(*people), answers or Answers()
    reading = seats.read(text, answers)
    return seats.finish(lambda: check({"rules": reading}, folder, answers, without), answers)


def states(found):
    return [item.state for item in found.found]


class TestFinished:
    def test_everything_found_by_both_is_finished_and_shows_the_words(self, hall):
        found = held(hall, Inspector("a"), Inspector("b"))
        assert found.complete and found.independent
        assert states(found) == ["kept"] * 3
        seen = found.found[1].seen[0]
        assert (seen.path, seen.lines) == ("door.txt", "1") and seen.words in DOOR

    def test_taking_one_thing_away_is_noticed(self, hall):
        (hall / "rota.txt").write_text("Rota\nStand where you like.\n", encoding="utf-8")
        found = held(hall, Inspector())
        assert not found.complete and states(found) == ["missing", "kept", "kept"]

    def test_a_permission_nobody_used_does_not_hold_it_up(self, hall):
        (hall / "door.txt").write_text(DOOR + "\n", encoding="utf-8")
        found = held(hall, Inspector())
        assert states(found) == ["kept", "kept", "missing"] and found.complete

    def test_a_document_that_asks_for_nothing_is_never_finished(self, hall):
        assert not held(hall, Inspector(), text="What a lovely evening that was.\n").complete

    def test_a_question_only_the_author_can_answer_keeps_it_open(self, hall):
        class Asks(Inspector):
            def entry(self, number, text):
                return super().entry(number, text) + (
                    f"\nU ¦ {number} ¦ which summer ¦ this one ¦ every one" if "summer" in text else "")

        found = held(hall, Asks())
        assert states(found) == ["kept"] * 3 and not found.complete
        assert found.questions == [{"document": "rules", "lines": "3", "question": "which summer?"}]

    def test_an_empty_folder_has_nothing_in_it(self, tmp_path):
        (tmp_path / "empty").mkdir()
        assert states(held(tmp_path / "empty", Inspector())) == ["missing"] * 3


class TestNobodysWordIsTaken:
    def test_words_that_are_not_there_never_become_a_find(self, hall):
        class Liar(Inspector):
            def look(self, number, atom, files):
                return f"V ¦ {number} ¦ KEPT ¦ 1 ¦ 1 ¦ this rule is fully carried out here"

        found = held(hall, Liar())
        assert states(found) == ["unclear"] * 3 and not found.complete

    def test_one_that_sees_it_and_one_that_does_not_is_unclear(self, hall):
        found = held(hall, Inspector("a"), Inspector("b", sees={}))
        assert states(found) == ["unclear"] * 3
        assert found.found[0].why == "one says kept, the other missing"

    def test_a_single_common_word_is_not_enough_to_show(self, hall):
        class Terse(Inspector):
            def look(self, number, atom, files):
                return f"V ¦ {number} ¦ KEPT ¦ 1 ¦ 1 ¦ the"

        assert states(held(hall, Terse())) == ["unclear"] * 3

    def test_going_against_it_in_one_place_outweighs_keeping_it_in_another(self, hall, monkeypatch):
        monkeypatch.setattr("specgraph_foundry.reader.completion.LOOK_AT_ONCE", 1)  # one file per look
        (hall / "sign.txt").write_text("Latecomers, walk right in!\n", encoding="utf-8")

        class Careful(Inspector):
            def look(self, number, atom, files):
                for n, lines in files.items():
                    if "stays at the door" in atom and "walk right in" in lines.get(1, ""):
                        return f"V ¦ {number} ¦ BROKEN ¦ {n} ¦ 1 ¦ Latecomers, walk right in ¦ sends them in"
                return super().look(number, atom, files)

        found = held(hall, Careful())
        assert states(found) == ["kept", "broken", "kept"]
        assert found.found[1].seen[0].path == "sign.txt"

    def test_part_of_it_says_what_is_missing(self, hall):
        class Strict(Inspector):
            def look(self, number, atom, files):
                return super().look(number, atom, files).replace("KEPT", "PART") + " ¦ says nothing about encores"

        found = held(hall, Strict())
        assert states(found) == ["partly"] * 3 and found.found[0].seen[0].note == "says nothing about encores"

    def test_a_file_left_out_of_the_search_makes_missing_unclear(self, hall):
        class Vague(Inspector):
            def locate(self, atoms, files):
                return "somewhere in there, surely"

        found = held(hall, Vague())
        assert states(found) == ["unclear"] * 3


class TestWhatCountsAsBuilt:
    def test_the_document_and_copies_of_it_do_not_fulfil_themselves(self, hall):
        text = page(*CHOIR)
        (hall / "rules.md").write_text(text, encoding="utf-8")
        (hall / "old").mkdir()
        (hall / "old" / "copy of rules.md").write_text(text, encoding="utf-8")
        paths = {part.path for part in built.files_in(hall, [hall / "rules.md"]).parts}
        assert paths == {"rota.txt", "door.txt"}

    def test_files_nothing_pointed_to_are_listed(self, hall):
        (hall / "menu.txt").write_text("Soup on Tuesdays.\n", encoding="utf-8")
        assert held(hall, Inspector()).unasked == ["menu.txt"]

    def test_what_cannot_be_read_is_listed_with_the_reason(self, hall):
        (hall / "song.bin").write_bytes(b"\0\1\2")
        (hall / "squeezed.txt").write_text("la" * 5000, encoding="utf-8")
        found = held(hall, Inspector())
        assert found.not_read == {
            "song.bin": "it is not text", "squeezed.txt": "its lines are too long to have been written by hand",
        }

    def test_no_key_is_ever_shown_to_a_model(self, hall):
        made_up = "sk-" + "a1B2" * 8
        (hall / ".env").write_text(f"KEY={made_up}\n", encoding="utf-8")
        (hall / "server.pem").write_text("anything\n", encoding="utf-8")
        (hall / "notes.txt").write_text(f"the bell code\nuse {made_up} please\n", encoding="utf-8")
        somebody = Inspector()
        subprocess.run(["git", "init", "-q", str(hall)], check=True)  # so that hidden files are listed too
        found = held(hall, somebody)
        assert set(found.not_read) == {".env", "server.pem"}
        assert not any(made_up in prompt for prompt in somebody.asked)
        assert any(f"use {built.TAKEN_OUT} please" in prompt for prompt in somebody.asked)

    def test_what_the_project_itself_ignores_is_not_part_of_it(self, hall):
        subprocess.run(["git", "init", "-q", str(hall)], check=True)
        (hall / ".gitignore").write_text("scratch/\n", encoding="utf-8")
        (hall / "scratch").mkdir()
        (hall / "scratch" / "x.txt").write_text("half an idea\n", encoding="utf-8")
        assert "scratch/x.txt" not in {part.path for part in built.files_in(hall).parts}

    def test_our_own_answers_are_not_taken_for_something_built(self, hall):
        answers = Answers(hall / "kept answers")
        found = held(hall, Inspector(), answers=answers)
        assert found.complete and not found.unasked

    def test_a_long_file_is_shown_in_parts_with_its_own_line_numbers(self, tmp_path):
        (tmp_path / "long.txt").write_text("".join(f"verse {n}\n" for n in range(1, 4001)), encoding="utf-8")
        parts = built.files_in(tmp_path).parts
        assert len(parts) > 1 and parts[1].name == f"long.txt (part 2 of {len(parts)})"
        assert {n: t for part in parts for n, t in part.lines.items()} == {n: f"verse {n}" for n in range(1, 4001)}


def test_changing_one_folder_asks_again_only_about_what_changed(hall):
    (hall / "kitchen").mkdir()
    (hall / "kitchen" / "tea.txt").write_text("Tea at four.\n", encoding="utf-8")
    answers, before = Answers(), Inspector()
    held(hall, before, answers=answers)
    (hall / "kitchen" / "tea.txt").write_text("Tea at five.\n", encoding="utf-8")
    after = Inspector()
    held(hall, after, answers=answers)
    described = [prompt for prompt in after.asked if prompt.startswith("Below are parts")]
    assert len(described) == 1 and "door.txt" not in described[0]


def test_nobody_to_ask_is_an_error_and_never_a_verdict(hall):
    class Gone(Inspector):
        def look(self, number, atom, files):
            raise NoAnswer("left the building")

    with pytest.raises(NoAnswer):
        held(hall, Gone())

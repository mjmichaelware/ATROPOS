"""What the code around the model makes of what the model understood.

The stand-in says what each line means. These show that meaning decides and
wording does not: the same rule in four voices is one atom, its opposite is
another, and a "must" that asks for nothing leaves nothing behind.
"""

import pytest

from specgraph_foundry.reader import Answers, NoModel, ReadingIncomplete, Seats, read_text
from stand_in import StandIn, seats

from .people import BAKERY, CHOIR, FERRY, NOISE, page


def read(text, *people, answers=None):
    return seats(*people).read(text, answers if answers is not None else Answers())


def understands(table, **more):
    return StandIn(table.get, **more)


def test_one_rule_in_three_voices_is_one_atom_that_rests_on_all_three():
    lines = list(BAKERY)
    reading = read(page(*lines[:3]), understands(BAKERY))
    assert [(a.then, a.lines) for a in reading.atoms] == [("it is thrown away only after its owner agrees", "1-3")]


def test_the_opposite_rule_is_a_different_atom_and_the_two_are_seen_to_clash():
    lines = list(BAKERY)
    clash = lambda a, b: "CONFLICTS" if "agrees" in a and "whoever" in b else ""  # noqa: E731
    reading = read(page(lines[0], lines[3]), understands(BAKERY, links=clash))
    assert len(reading.atoms) == 2
    assert [(link.first, link.second, link.kind) for link in reading.links] == [(1, 2, "CONFLICTS")]


def test_a_must_that_asks_for_nothing_leaves_nothing():
    reading = read(page(*NOISE), understands(BAKERY))
    assert reading.complete and not reading.atoms


@pytest.mark.parametrize("line", FERRY)
def test_any_language_is_read_and_its_exact_words_are_kept(line):
    text = page("Voorwoord.", line)
    reading = read(text, understands(FERRY))
    atom, = reading.atoms
    assert atom.quote == line
    assert text.encode()[atom.byte_start:atom.byte_end].decode() == line


def test_what_the_text_says_and_how_strongly_are_kept_apart():
    reading = read(page(*CHOIR), understands(CHOIR))
    assert [a.strength for a in reading.atoms] == ["must", "must", "may"]
    assert reading.atoms[0].statement == "nothing blocks the view from the front row to the conductor"
    assert reading.atoms[1].statement.startswith("a singer arrives during a piece: ")


def test_atoms_far_apart_are_still_put_side_by_side():
    filler = [f"Rehearsal number {n} was lovely." for n in range(3000)]
    lines = list(CHOIR)
    needs = lambda a, b: "NEEDS" if "door until" in a and "view" in b else ""  # noqa: E731
    reading = read(page(lines[0], *filler, lines[1]), understands(CHOIR, links=needs))
    assert [(link.first, link.second, link.kind) for link in reading.links] == [(2, 1, "NEEDS")]


def test_the_same_document_and_answers_give_the_same_atoms_without_asking_anybody():
    answers = Answers()
    first = read(page(*CHOIR), understands(CHOIR), answers=answers)
    assert read_text(page(*CHOIR), answers).to_dict() == first.to_dict()


def test_a_reader_who_changes_their_mind_does_not_change_what_was_read():
    answers = Answers()
    first = read(page(*CHOIR), understands(CHOIR), answers=answers)
    assert read(page(*CHOIR), understands({}), answers=answers).to_dict() == first.to_dict()


def test_nobody_in_the_seat_is_an_error_not_a_guess():
    with pytest.raises(NoModel, match="Nothing was guessed"):
        Seats().read(page(*CHOIR), Answers())


class TestTwoJudges:
    LINE = "Late singers wait at the door until the piece is over."

    def bold(self, **more):
        """Reads the line as a rule about silence instead."""
        return StandIn({self.LINE: ("must", "during a piece", "nobody speaks at the door")}.get, **more)

    def test_the_second_judge_is_said_to_be_independent_only_when_it_is_somebody_else(self):
        text = page(*CHOIR)
        assert read(text, understands(CHOIR, name="a"), understands(CHOIR, name="b")).independent
        assert not read(text, understands(CHOIR, name="a")).independent
        assert not read(text, understands(CHOIR, name="a"), understands(CHOIR, name="a")).independent

    def test_when_they_cannot_agree_the_author_is_asked_and_no_atom_is_made(self):
        class Drops(StandIn):
            def judge(self, groups):
                return "G1 ¦ DROP ¦ only history"

            def settle(self, cases):
                return "\n".join(f"{case} ¦ OPEN ¦ Do late singers wait outside, or go home?" for case in cases)

        reading = read(page(self.LINE), understands(CHOIR), Drops(CHOIR.get, name="b"))
        assert not reading.atoms
        assert reading.questions == [{"lines": "1", "question": "Do late singers wait outside, or go home?"}]
        assert reading.looked_again == 1

    def test_a_pick_without_the_words_that_decide_it_does_not_count(self):
        class Drops(StandIn):
            def judge(self, groups):
                return "G1 ¦ DROP ¦ only history"

            def settle(self, cases):
                return "\n".join(f"{case} ¦ PICK ¦ P ¦ words that are not there" for case in cases)

        with pytest.raises(ReadingIncomplete, match="never judged"):
            read(page(self.LINE), understands(CHOIR), Drops(CHOIR.get, name="b"))

    def test_a_reason_for_dropping_is_kept(self):
        class Drops(StandIn):
            def judge(self, groups):
                return "G1 ¦ DROP ¦ only history"

        reading = read(page(self.LINE), Drops(CHOIR.get))
        assert reading.dropped == [
            {"lines": "1", "said": "the singer stays at the door until it ends", "why": "only history"}
        ]

    def test_an_entry_only_one_reader_found_is_marked_as_such(self):
        class Shortsighted(StandIn):
            def read(self, lines, prompt):
                if "furthest" in prompt:
                    return super().read(lines, prompt)
                return "\n".join(f"N ¦ {n} ¦ chatter" for n in lines)

        reading = read(page(self.LINE), Shortsighted(CHOIR.get))
        assert reading.atoms[0].readings == ("furthest",)


class TestRepeats:
    LINES = ("The bell rings twice before we sail.", "Nobody boards after that.", "As I said, two rings, then we go.")
    MEANS = {LINES[0]: ("must", "before leaving", "the bell rings twice"), LINES[2]: ("must", "before leaving", "two rings")}

    def judged(self, verdict, **more):
        class Judge(StandIn):
            def judge(self, groups):
                return verdict

        return read(page(*self.LINES), Judge(self.MEANS.get, **more))

    def test_a_repeat_adds_its_lines_to_what_it_repeats(self):
        atom, = self.judged("G1 ¦ SAME ¦ 1\nG2 ¦ DUP ¦ G1").atoms
        assert (atom.then, atom.lines) == ("the bell rings twice", "1, 3")

    def test_a_repeat_of_something_dropped_is_dropped_with_it(self):
        reading = self.judged("G1 ¦ DROP ¦ an old habit\nG2 ¦ DUP ¦ G1")
        assert [d["why"] for d in reading.dropped] == ["an old habit"] * 2 and not reading.questions

    def test_a_repeat_of_a_later_or_unknown_one_is_not_accepted(self):
        with pytest.raises(ReadingIncomplete):
            self.judged("G1 ¦ DUP ¦ G2\nG2 ¦ DUP ¦ G7")


def test_the_author_is_asked_once_however_many_readers_stumble():
    class Stumbles(StandIn):
        def entry(self, number, text):
            return f"U ¦ {number} ¦ which bell ¦ the first ¦ the last"

    assert read("Leave at the bell.\n\nAt the bell, I said.\n", Stumbles(CHOIR.get)).questions == [
        {"lines": "1, 3", "question": "which bell?"}
    ]

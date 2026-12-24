"""When a text contradicts itself, its own rules decide, and after them only its author."""

import pytest

from specgraph_foundry.reader import Answers, ReadingIncomplete
from specgraph_foundry.reader.completion import check
from stand_in import StandIn, seats

from .people import BAKERY, page

ASK, TOSS = list(BAKERY)[0], list(BAKERY)[3]
COLD = list(BAKERY)[4]
RULE = "What is said about owners goes above whatever else is written here."


def clash(a, b):
    return "CONFLICTS" if "agrees" in a and "whoever" in b else ""


def rule_for(word):
    """Points at the rule, where it is written, and says that the demand with this word stands."""
    def stands(lines, a, b):
        at = next((number for number, text in lines.items() if text == RULE), None)
        chosen = a if word in a else b
        return f"{chosen.split('.')[0]} ¦ {at}" if at else "NONE"
    return stands


def someone(name="ann", stands=lambda lines, a, b: "NONE"):
    return StandIn(BAKERY.get, name, links=clash, stands=stands)


def read(text, *people):
    return seats(*people).read(text, Answers())


def test_a_rule_of_the_author_settles_it_and_what_fell_is_kept_on_record():
    reading = read(page(ASK, TOSS, RULE), someone(stands=rule_for("agrees")), someone("bob", rule_for("agrees")))
    assert [atom.then for atom in reading.atoms] == [BAKERY[ASK][2]]
    assert reading.overruled == [{"lines": "2", "said": BAKERY[TOSS][2], "stands": BAKERY[ASK][2], "by_lines": "3"}]
    assert not reading.questions and not reading.disputed and not reading.links


def test_without_a_rule_both_wait_and_the_author_is_asked_once():
    reading = read(page(ASK, TOSS, COLD), someone(), someone("bob"))
    assert reading.disputed == [1, 2] and len(reading.atoms) == 3
    question, = reading.questions
    assert question["lines"] == "1-2"
    assert BAKERY[ASK][2] in question["question"] and BAKERY[TOSS][2] in question["question"]


def test_two_who_read_the_rule_differently_decide_nothing():
    reading = read(page(ASK, TOSS, RULE), someone(stands=rule_for("agrees")), someone("bob", rule_for("whoever")))
    assert reading.disputed == [1, 2] and not reading.overruled


def test_one_alone_cannot_overrule_the_author():
    reading = read(page(ASK, TOSS, RULE), someone(stands=rule_for("agrees")), someone("bob"))
    assert reading.disputed == [1, 2] and not reading.overruled


def test_a_rule_that_is_not_in_the_text_is_no_answer():
    made_up = someone(stands=lambda lines, a, b: "1 ¦ 99")
    with pytest.raises(ReadingIncomplete, match="never judged"):
        read(page(ASK, TOSS), made_up)


def test_what_both_find_possible_together_is_no_dispute():
    fine = lambda lines, a, b: "BOTH"  # noqa: E731
    reading = read(page(ASK, TOSS), someone(stands=fine), someone("bob", fine))
    assert len(reading.atoms) == 2 and not reading.questions and not reading.links


def test_nothing_is_finished_while_the_author_has_to_choose(tmp_path):
    (tmp_path / "shelf.txt").write_text("cold oven first\n", encoding="utf-8")

    class Inspector(StandIn):
        def look(self, number, atom, files):
            return f"V ¦ {number} ¦ KEPT ¦ 1 ¦ 1 ¦ cold oven first"

    bench = seats(Inspector(BAKERY.get, "ann", links=clash), Inspector(BAKERY.get, "bob", links=clash))
    answers = Answers()
    reading = bench.read(page(ASK, TOSS, COLD), answers)
    found = bench.finish(lambda: check({"rules": reading}, tmp_path, answers), answers)
    assert [item.statement.split(": ")[-1] for item in found.found] == [BAKERY[COLD][2]]
    assert len(found.questions) == 1 and not found.complete

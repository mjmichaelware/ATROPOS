"""Every way a model has been seen to get an answer wrong, and what must come of it."""

import pytest

from specgraph_foundry.reader import Answers, ReadingIncomplete
from stand_in import StandIn, seats

from .people import CHOIR, page

TEXT = page(*CHOIR)
GOOD = StandIn(CHOIR.get)


class Once(StandIn):
    """Makes one mistake the first time each question is asked, then answers well."""

    def __init__(self, mistake):
        super().__init__(CHOIR.get)
        self.mistake = mistake

    def ask(self, prompt):
        good = super().ask(prompt)
        again = "could not be used here" in prompt or "Another pass already covered" in prompt
        return good if again else self.mistake(good)


def swap(reply, old, new):
    return "\n".join(line.replace(old, new) for line in reply.split("\n"))


RECOVERED = {
    "a greeting and nothing else": lambda r: "Sure! Here is what I found.",
    "words that are not in the text": lambda r: swap(r, "Whoever stands in the front row", "Everyone sits at the back"),
    "a line left out": lambda r: "\n".join(r.split("\n")[1:]) or "nothing",
    "a strength of its own making": lambda r: swap(r, "¦ must ¦", "¦ absolutely ¦"),
    "line numbers that do not exist": lambda r: swap(r, "A ¦ 1 ¦", "A ¦ 900 ¦"),
    "an empty field": lambda r: swap(r, "¦ always ¦", "¦  ¦"),
}
HARMLESS = {
    "another separator": lambda r: swap(r, "¦", "|"),
    "a table": lambda r: "\n".join(f"| {line.replace('¦', '|')} |" for line in r.split("\n")),
    "bullets, bold and a code fence": lambda r: "```\n" + "\n".join(f"- **{line}**" for line in r.split("\n")) + "\n```",
    "chatter around the answer": lambda r: f"Of course:\n{r}\nLet me know if you need more!",
    "a wrong line number close by": lambda r: swap(r, "A ¦ 2 ¦", "A ¦ 3 ¦"),
}


def atoms(person):
    reading = seats(person).read(TEXT, Answers())
    return [(a.strength, a.when, a.then) for a in reading.atoms]


@pytest.mark.parametrize("mistake", [*RECOVERED.values(), *HARMLESS.values()], ids=[*RECOVERED, *HARMLESS])
def test_a_mistake_made_once_changes_nothing_in_the_end(mistake):
    assert atoms(Once(mistake)) == atoms(GOOD)


class TestMistakesThatDoNotStop:
    def test_a_line_nobody_ever_accounts_for_stops_the_reading_and_is_named(self):
        class Skips(StandIn):
            def read(self, lines, prompt):
                return super().read({n: t for n, t in lines.items() if n != "2"} or {"1": "x"}, prompt)

        with pytest.raises(ReadingIncomplete, match="nobody accounted for lines 2") as error:
            seats(Skips(CHOIR.get)).read(TEXT, Answers())
        assert error.value.reading.unread == [2]

    def test_a_line_one_way_skipped_but_another_read_is_counted_not_hidden(self):
        class Skips(StandIn):
            def read(self, lines, prompt):
                skip = "2" if "as a story" in prompt else ""
                return super().read({n: t for n, t in lines.items() if n != skip} or {"1": "x"}, prompt)

        reading = seats(Skips(CHOIR.get)).read(TEXT, Answers())
        assert reading.thin_lines == 1 and len(reading.atoms) == 3

    def test_waving_a_whole_text_off_as_noise_in_one_go_is_refused(self):
        class Lazy(StandIn):
            def read(self, lines, prompt):
                numbers = sorted(map(int, lines))
                return f"N ¦ {numbers[0]}-{numbers[-1]} ¦ just talk"

        text = page(*[f"Line {n} asks for something." for n in range(100)])
        with pytest.raises(ReadingIncomplete):
            seats(Lazy(CHOIR.get)).read(text, Answers())

    def test_unusable_answers_are_forgotten_so_that_the_next_run_asks_again(self, tmp_path):
        class Useless(StandIn):
            def ask(self, prompt):
                return "I would rather talk about the weather."

        answers = Answers(tmp_path)
        with pytest.raises(ReadingIncomplete):
            seats(Useless(CHOIR.get)).read(TEXT, answers)
        assert len(seats(GOOD).read(TEXT, Answers(tmp_path)).atoms) == 3

    def test_links_nobody_can_give_stop_the_reading_because_the_order_would_be_wrong(self):
        class NoLinks(StandIn):
            def link(self, first, second):
                return "They all seem related somehow."

        with pytest.raises(ReadingIncomplete, match="bear on each other"):
            seats(NoLinks(CHOIR.get)).read(TEXT, Answers())

    def test_an_atom_nobody_can_sort_is_kept_and_marked(self):
        class NoSort(StandIn):
            def sort(self, atoms):
                return "\n".join(f"S ¦ {n} ¦ MUSICAL ¦ LISTENING ¦ -" for n, _ in atoms)

        reading = seats(NoSort(CHOIR.get)).read(TEXT, Answers())
        assert reading.unsorted == [1, 2, 3] and reading.atoms[0].kinds == ()

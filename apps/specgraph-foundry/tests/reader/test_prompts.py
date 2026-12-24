"""The skill must not lean on any one document: nothing we make and nothing we test with is in a prompt."""

import re

import pytest

from specgraph_foundry.reader import prompts, sorting

from .people import BAKERY, CHOIR, FERRY, NOISE

PROMPTS = {
    **{way: prompts.read(way, "") for way in prompts.WAYS},
    "judge": prompts.judge("", ""),
    "settle": prompts.settle("", ""),
    "sort": prompts.sort("", sorting.KINDS, sorting.CHECKS),
    "link": prompts.link("", ""),
    "which stands": prompts.which_stands("", ""),
}


@pytest.mark.parametrize("prompt", PROMPTS.values(), ids=PROMPTS.keys())
class TestPromptsKnowNothing:
    def test_no_product_person_file_or_address_is_named(self, prompt):
        ours = r"atropos|specgraph|foundry|dopamine|lakehouse|kotlin|python|gradle|github|agent|claude|gemini|gpt|qwen"
        assert not re.search(ours, prompt, re.I)
        assert not re.search(r"https?://|\b\w+\.(?:md|txt|py|kt|json|pdf)\b", prompt)

    def test_no_example_comes_from_a_text_we_test_with(self, prompt):
        said = " ".join(prompt.casefold().split())
        for text in [*BAKERY, *CHOIR, *FERRY, *NOISE, *(m[2] for m in {**BAKERY, **CHOIR, **FERRY}.values())]:
            words = text.casefold().split()
            for start in range(max(1, len(words) - 3)):
                assert " ".join(words[start:start + 4]) not in said


def test_a_text_that_holds_a_marker_is_passed_on_untouched():
    prompt = prompts.read("story", "1\tWrite to @TEXT@ or @AGAIN@ at noon")
    assert "1\tWrite to @TEXT@ or @AGAIN@ at noon" in prompt


def test_all_three_ways_ask_differently_about_the_same_text():
    asked = {prompts.read(way, "1\tsomething") for way in prompts.WAYS}
    assert len(asked) == 3

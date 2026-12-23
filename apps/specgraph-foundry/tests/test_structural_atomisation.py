"""A document whose lines a PDF extractor shredded is put back together before anybody reads it."""

import unittest

from specgraph_foundry.compiler.format_adapters import (
    repair_wrapped_text,
    wrap_damage_ratio,
)


class TestWrapDamage(unittest.TestCase):
    def test_one_word_per_line_is_detected(self):
        damaged = "Read\nthe\nmanifest\nfor\nthe\nbuild\n"

        self.assertGreater(wrap_damage_ratio(damaged), 0.9)

    def test_ordinary_prose_is_not_flagged(self):
        healthy = "The engine reads the manifest.\nIt then publishes a result.\n"

        self.assertLess(wrap_damage_ratio(healthy), 0.3)

    def test_repair_rejoins_a_shredded_line(self):
        self.assertEqual(
            repair_wrapped_text("Read the manifest\nfor\nthe\nbuild\n").strip(),
            "Read the manifest for the build",
        )

    def test_repair_leaves_structural_openers_alone(self):
        # A genuine one-word bullet is not damage, and folding it into the line
        # above would silently destroy a declared item.
        text = "- alpha\n- beta\n- gamma\n"

        self.assertEqual(repair_wrapped_text(text), text)


if __name__ == "__main__":
    unittest.main()

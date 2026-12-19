"""SD12-AF-05 red-first: each refusal fires on a planted fake and stays quiet on an honest test."""
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import kotlin_tests  # noqa: E402
import test_anti_fake  # noqa: E402
import test_reality  # noqa: E402

PROD = """package atropos.demo

class Adder { fun add(a: Int, b: Int) = a + b }
"""

HEADER = """package atropos.demo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AdderTest {
"""


def test_file(body: str) -> str:
    return HEADER + body + "\n}\n"


class TestRealityTest(test_anti_fake.GateTest):
    def setUp(self) -> None:
        super().setUp()
        kotlin_tests._INDEX = None
        self.write("src/main/kotlin/atropos/demo/Adder.kt", PROD)
        self.base = self.commit()

    def tearDown(self) -> None:
        kotlin_tests._INDEX = None
        super().tearDown()

    def errors_for(self, body: str) -> list[str]:
        self.write("src/test/kotlin/atropos/demo/AdderTest.kt", test_file(body))
        self.commit()
        return self.run_check(test_reality).errors

    def test_assertion_free_test_fails(self) -> None:
        errors = self.errors_for("    @Test\n    fun adds() {\n        Adder().add(1, 2)\n    }")
        self.assertTrue(any("assertion-free-test" in e for e in errors), errors)

    def test_assertion_in_local_helper_counts(self) -> None:
        errors = self.errors_for(
            "    private fun expectSum(n: Int) = assertEquals(3, n)\n"
            "    @Test\n    fun adds() {\n        expectSum(Adder().add(1, 2))\n    }")
        self.assertEqual([], errors)

    def test_tautologies_fail(self) -> None:
        for line in ("assertTrue(true)", "assertEquals(x, x)", 'assertEquals("a", "a")'):
            with self.subTest(line=line):
                errors = self.errors_for(
                    f"    @Test\n    fun adds() {{\n        val x = Adder().add(1, 2)\n        {line}\n    }}")
                self.assertTrue(any("tautological-assertion" in e for e in errors), errors)

    def test_determinism_check_is_not_a_tautology(self) -> None:
        errors = self.errors_for(
            "    @Test\n    fun deterministic() {\n        assertEquals(Adder().add(1, 2), Adder().add(1, 2))\n    }")
        self.assertEqual([], errors)

    def test_string_contents_are_compared_not_masked(self) -> None:
        errors = self.errors_for(
            '    @Test\n    fun differ() {\n        assertEquals("a", "b" + Adder().add(0, 0))\n    }')
        self.assertFalse(any("tautological" in e for e in errors), errors)

    def test_test_of_its_own_constants_fails(self) -> None:
        errors = self.errors_for(
            '    private val ids = listOf("home", "work")\n'
            '    @Test\n    fun spine() {\n        assertTrue(ids.contains("home"))\n    }')
        self.assertTrue(any("mock-only-test" in e for e in errors), errors)

    def test_hand_written_fake_does_not_count_as_reality(self) -> None:
        errors = self.errors_for(
            "    private class FakeAdder { fun add(a: Int, b: Int) = 3 }\n"
            "    @Test\n    fun adds() {\n        assertEquals(3, FakeAdder().add(1, 2))\n    }")
        self.assertTrue(any("mock-only-test" in e for e in errors), errors)

    def test_property_built_from_production_counts(self) -> None:
        errors = self.errors_for(
            "    private val adder = Adder()\n"
            "    @Test\n    fun adds() {\n        assertEquals(3, adder.add(1, 2))\n    }")
        self.assertEqual([], errors)

    def test_untouched_legacy_test_is_only_a_warning(self) -> None:
        self.write("src/test/kotlin/atropos/demo/AdderTest.kt", test_file(
            "    @Test\n    fun legacy() {\n        Adder().add(1, 2)\n    }\n"))
        self.base = self.commit()
        self.write("src/test/kotlin/atropos/demo/AdderTest.kt", test_file(
            "    @Test\n    fun legacy() {\n        Adder().add(1, 2)\n    }\n\n"
            "    @Test\n    fun honest() {\n        assertEquals(3, Adder().add(1, 2))\n    }"))
        self.commit()
        report = self.run_check(test_reality)
        self.assertEqual([], report.errors)
        self.assertTrue(any("assertion-free-test" in w for w in report.warnings), report.warnings)


if __name__ == "__main__":
    unittest.main()

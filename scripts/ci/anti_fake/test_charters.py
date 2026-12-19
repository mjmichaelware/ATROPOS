"""Adversarial tests for SD12-TT-02's charter checks."""
import unittest

import charters
import test_anti_fake

GOOD = '''@Charter(id = "CH-x-01", guards = ["SD12-TT-02"], statement = "If x, then y.", hit = "y holds", miss = "y fails")
class XTest {
'''
BODY = '''    @Test
    fun `y holds`() { assertEquals(1, 1) }
}
'''


class ChartersTest(test_anti_fake.GateTest):
    path = "src/test/kotlin/a/XTest.kt"

    def errors(self, base=None):
        return self.run_check(charters, base).errors

    def test_uncharted_new_test_fails(self) -> None:
        self.write(self.path, "class XTest {\n" + BODY)
        self.commit()
        self.assertTrue(any("charter-missing" in e for e in self.errors()))

    def test_charter_first_then_body_passes(self) -> None:
        self.write(self.path, GOOD + "}\n")
        self.commit()
        self.write(self.path, GOOD + BODY)
        self.commit()
        self.assertEqual([], self.errors())

    def test_charter_and_body_in_one_commit_fails(self) -> None:
        self.write(self.path, GOOD + BODY)
        self.commit()
        self.assertTrue(any("charter-after-body" in e for e in self.errors()))

    def test_unknown_guard_fails(self) -> None:
        self.write(self.path, GOOD.replace("SD12-TT-02", "MADE-UP-99") + "}\n")
        self.commit()
        self.assertTrue(any("charter-unknown-guard" in e for e in self.errors()))

    def test_charter_without_if_then_or_miss_fails(self) -> None:
        bad = GOOD.replace('"If x, then y."', '"Checks y."').replace(', miss = "y fails"', "")
        self.write(self.path, bad + "}\n")
        self.commit()
        errors = self.errors()
        self.assertTrue(any("if-then" in e for e in errors))
        self.assertTrue(any("hit and miss" in e for e in errors))

    def test_paren_inside_statement_does_not_break_parsing(self) -> None:
        text = GOOD.replace('"If x, then y."', '"If f(x) is called, then y."')
        found, uncharted = charters.parse(text + BODY)
        self.assertEqual("XTest", found[0]["scope"])
        self.assertEqual([], uncharted)

    def test_function_level_charter_covers_only_its_function(self) -> None:
        src = ('class XTest {\n'
               '    @Charter(id = "CH-x-02", guards = ["SD12-TT-02"], statement = "If a, then b.", hit = "h", miss = "m")\n'
               '    @Test\n    fun a() {}\n'
               '    @Test\n    fun b() {}\n}\n')
        found, uncharted = charters.parse(src)
        self.assertEqual("a", found[0]["scope"])
        self.assertEqual(["b"], uncharted)


if __name__ == "__main__":
    unittest.main()

"""Adversarial tests for SD12-TT-01's foreign-test-framework check."""
import unittest

import test_anti_fake

import test_frameworks


class TestFrameworkTest(test_anti_fake.GateTest):
    def test_jupiter_import_in_test_fails(self) -> None:
        self.write("src/test/kotlin/a/ATest.kt", "import org.junit.jupiter.api.Test\nclass ATest\n")
        self.commit()
        report = self.run_check(test_frameworks)
        self.assertEqual(1, len(report.errors))
        self.assertIn("foreign-test-framework", report.errors[0])

    def test_kotlin_test_import_passes(self) -> None:
        self.write("src/test/kotlin/a/ATest.kt", "import kotlin.test.Test\nclass ATest\n")
        self.commit()
        self.assertEqual([], self.run_check(test_frameworks).errors)

    def test_jupiter_mentioned_in_production_string_is_not_a_test_concern(self) -> None:
        self.write("src/main/kotlin/a/Doc.kt", "val s = \"import org.junit.jupiter.api.Test\"\n")
        self.commit()
        self.assertEqual([], self.run_check(test_frameworks).errors)


if __name__ == "__main__":
    unittest.main()

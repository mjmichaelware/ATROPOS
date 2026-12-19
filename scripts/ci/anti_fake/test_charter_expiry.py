"""Adversarial tests for SD12-TT-03's charter-expired check."""
import datetime
import unittest

import charter_expiry
import test_anti_fake
from report import Report

TEMPLATE = ('@Charter(id = "CH-e-01", guards = ["SD12-TT-03"], statement = "If x, then y.", hit = "h", miss = "m", '
            'reviewBy = "{date}")\nclass ETest {{\n}}\n')


class ExpiryTest(test_anti_fake.GateTest):
    def run_on(self, date: str, today: str) -> Report:
        self.write("src/test/kotlin/e/ETest.kt", TEMPLATE.format(date=date))
        report = Report()
        charter_expiry.check(report, "", "", [], today=datetime.date.fromisoformat(today))
        return report

    def test_future_review_is_silent(self) -> None:
        report = self.run_on("2027-06-01", "2026-12-19")
        self.assertEqual(([], []), (report.errors, report.warnings))

    def test_due_review_warns(self) -> None:
        report = self.run_on("2026-12-01", "2026-12-19")
        self.assertEqual(1, len(report.warnings))
        self.assertEqual([], report.errors)

    def test_review_more_than_thirty_days_late_fails(self) -> None:
        self.assertEqual(1, len(self.run_on("2026-11-01", "2026-12-19").errors))


if __name__ == "__main__":
    unittest.main()

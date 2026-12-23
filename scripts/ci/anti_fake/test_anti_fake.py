"""Adversarial tests for the anti-faking gate, each run against a throwaway git repository.

    python3 -m unittest discover -s scripts/ci/anti_fake -p 'test_*.py'
"""
import os
import subprocess
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import comment_only_atoms  # noqa: E402
import ledger_claims  # noqa: E402
import loc_limits  # noqa: E402
import placeholders  # noqa: E402
from diff_range import changed_files  # noqa: E402
from report import Report  # noqa: E402


def sh(*args: str) -> str:
    return subprocess.run(args, check=True, capture_output=True, text=True).stdout.strip()


class GateTest(unittest.TestCase):
    def setUp(self) -> None:
        self.cwd = os.getcwd()
        self.tmp = tempfile.TemporaryDirectory()
        os.chdir(self.tmp.name)
        sh("git", "init", "-q")
        sh("git", "config", "user.email", "gate@test")
        sh("git", "config", "user.name", "gate")
        self.write("README.md", "seed\n")
        self.base = self.commit()

    def tearDown(self) -> None:
        os.chdir(self.cwd)
        self.tmp.cleanup()

    def write(self, path: str, text: str) -> None:
        os.makedirs(os.path.dirname(path) or ".", exist_ok=True)
        with open(path, "w", encoding="utf-8", newline="\n") as handle:
            handle.write(text)

    def commit(self, message: str = "c") -> str:
        sh("git", "add", "-A")
        sh("git", "commit", "-q", "-m", message, "--allow-empty")
        return sh("git", "rev-parse", "HEAD")

    def run_check(self, module, base: str | None = None) -> Report:
        head = sh("git", "rev-parse", "HEAD")
        report = Report()
        module.check(report, base or self.base, head, changed_files(base or self.base, head))
        return report

    def test_new_file_over_hard_cap_fails_and_soft_cap_warns(self) -> None:
        self.write("src/Big.kt", "val x = 1\n" * 501)
        self.write("src/Mid.kt", "val y = 1\n" * 351)
        self.commit()
        report = self.run_check(loc_limits)
        self.assertEqual(1, len(report.errors))
        self.assertIn("Big.kt", report.errors[0])
        self.assertEqual(1, len(report.warnings))

    def test_exactly_500_lines_passes_hard_cap(self) -> None:
        self.write("src/Edge.kt", "val x = 1\n" * 500)
        self.commit()
        self.assertEqual([], self.run_check(loc_limits).errors)

    def test_legacy_over_cap_file_fails_only_when_it_grows(self) -> None:
        self.write("src/Legacy.kt", "val x = 1\n" * 600)
        legacy = self.commit()
        self.write("src/Legacy.kt", "val x = 2\n" + "val x = 1\n" * 599)
        self.commit()
        same = self.run_check(loc_limits, legacy)
        self.assertEqual([], same.errors)
        self.assertEqual(1, len(same.warnings))
        self.write("src/Legacy.kt", "val x = 1\n" * 610)
        self.commit()
        self.assertEqual(1, len(self.run_check(loc_limits, legacy).errors))

    def test_atom_id_planted_only_in_comment_fails(self) -> None:
        self.write("src/Real.kt", "fun real() = 1\n")
        start = self.commit()
        self.write("src/Real.kt", "// Implements SD7-T1-070 and Atom 7.3\nfun real() = 1\n")
        self.commit()
        report = self.run_check(comment_only_atoms, start)
        self.assertEqual(1, len(report.errors))
        self.assertIn("SD7-T1-070", report.errors[0])

    def test_atom_comment_with_real_code_passes(self) -> None:
        self.write("src/Real.kt", "// Implements SD7-T1-070\nfun real() = 2\n")
        self.commit()
        self.assertEqual([], self.run_check(comment_only_atoms).errors)

    def test_ledger_claim_without_code_fails(self) -> None:
        self.write("docs/PROGRESS_LEDGER.md", "### Batch 9 VERIFIED green\n")
        self.commit()
        self.assertEqual(1, len(self.run_check(ledger_claims).errors))

    def test_ledger_claim_with_code_passes(self) -> None:
        self.write("docs/PROGRESS_LEDGER.md", "### Batch 9 VERIFIED green\n")
        self.write("src/Work.kt", "fun work() = 3\n")
        self.commit()
        self.assertEqual([], self.run_check(ledger_claims).errors)

    def test_placeholder_in_production_fails_but_not_in_tests(self) -> None:
        self.write("src/main/Stub.kt", "fun stub(): Int = TODO(\"later\")\n")
        self.write("src/test/StubTest.kt", "fun pending(): Int = TODO()\n")
        self.write("src/main/Fake.py", "def ok():\n    return True  # stub\n")
        self.commit()
        report = self.run_check(placeholders)
        self.assertEqual(2, len(report.errors))
        self.assertFalse(any("StubTest" in e for e in report.errors))

    def test_truncated_and_binary_files_do_not_crash_the_gate(self) -> None:
        with open("src_blob.kt", "wb") as handle:
            handle.write(b"fun a() {\n\xff\xfe\x00 truncated")
        self.commit()
        for module in (loc_limits, comment_only_atoms, placeholders, ledger_claims):
            self.run_check(module)


if __name__ == "__main__":
    unittest.main()

"""SD12-AF-07: ledger atom claims need a matching code commit in the same range."""
import unittest

import ledger_claims
import test_anti_fake


class LedgerBalanceTest(test_anti_fake.GateTest):
    def test_atom_claimed_without_a_commit_naming_it_fails(self) -> None:
        self.write("docs/PROGRESS_LEDGER.md", "- SD12-AF-07 VERIFIED complete\n")
        self.write("src/Other.kt", "fun other() = 1\n")
        self.commit("unrelated work")
        errors = self.run_check(ledger_claims).errors
        self.assertEqual(1, len(errors))
        self.assertIn("title=ledger-claim-unbalanced", errors[0])

    def test_atom_claimed_with_a_code_commit_naming_it_passes(self) -> None:
        self.write("src/Balance.kt", "fun balance() = 2\n")
        self.commit("SD12-AF-07: claims balance")
        self.write("docs/PROGRESS_LEDGER.md", "- SD12-AF-07 VERIFIED complete\n")
        self.commit("ledger row")
        self.assertEqual([], self.run_check(ledger_claims).errors)

    def test_naming_it_only_in_a_docs_commit_does_not_count(self) -> None:
        self.write("docs/notes.md", "SD12-AF-07 notes\n")
        self.commit("SD12-AF-07: notes only")
        self.write("src/Other.kt", "fun other() = 1\n")
        self.write("docs/PROGRESS_LEDGER.md", "- SD12-AF-07 VERIFIED complete\n")
        self.commit("misc")
        self.assertEqual(1, len(self.run_check(ledger_claims).errors))


if __name__ == "__main__":
    unittest.main()

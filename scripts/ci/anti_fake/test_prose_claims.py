import json
import os

import prose_claims
import test_anti_fake

GOOD = {"id": "P20L-C-007", "document": "law", "statement": "If x, then y.",
        "glossary": {"t": "atropos.core.phase20.Phase20Laws.validateSeparationOfDuties"},
        "links": [{"target": "src/main/kotlin/atropos/core/phase20/Phase20Laws.kt",
                   "evidence": "DEFINES_GLOSSARY_SYMBOL", "proposedBy": "a", "confirmedBy": "b"}],
        "check": "atropos.core.phase20.Phase20LawsTest"}


class ProseClaimsTest(test_anti_fake.GateTest):
    def _run(self, claims, sources=None):
        for path, text in (sources or {}).items():
            self.write(path, text)
        self.write(prose_claims.CLAIMS, json.dumps({"claims": claims}))
        return self.run_check(prose_claims)

    LAWS = {"src/main/kotlin/atropos/core/phase20/Phase20Laws.kt":
            "package atropos.core.phase20\n\nclass Phase20Laws {\n    fun validateSeparationOfDuties(a: String, b: String) {}\n}\n"}

    def test_complete_claim_passes(self):
        report = self._run([GOOD], self.LAWS)
        self.assertEqual([], report.errors)
        self.assertEqual([], report.warnings)

    def test_keyword_link_self_confirmation_and_missing_symbol_fail(self):
        bad = dict(GOOD, glossary={"t": "atropos.core.phase20.Phase20Laws.noSuchMember"},
                   links=[{"target": "src/main/kotlin/atropos/core/phase20/Phase20Laws.kt",
                           "evidence": "KEYWORD", "proposedBy": "a", "confirmedBy": "a"}])
        messages = " ".join(self._run([bad], self.LAWS).errors)
        self.assertIn("does not exist in code", messages)
        self.assertIn("keyword links are forbidden", messages)
        self.assertIn("confirmed by its own proposer", messages)

    def test_unconfirmed_link_only_warns(self):
        pending = dict(GOOD, links=[dict(GOOD["links"][0], confirmedBy=None)], check=None)
        report = self._run([pending], self.LAWS)
        self.assertEqual([], report.errors)
        self.assertEqual(1, len(report.warnings))

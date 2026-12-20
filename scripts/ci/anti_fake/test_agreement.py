"""SD12-AF-08: the agreement step compares only shared rule modules and names what is missing."""
import unittest

import agreement


class AgreementTest(unittest.TestCase):
    def test_agreement_on_shared_modules_ignores_unshared_titles(self) -> None:
        gate = ({"loc_limits", "orphan_files"}, {"loc-hard-cap|A.kt", "orphan-file|B.kt"})
        engine = ({"loc_limits"}, {"loc-hard-cap|A.kt"})
        self.assertEqual(([], [], ["orphan_files"]), agreement.compare(gate, engine))

    def test_disagreement_is_reported_both_ways(self) -> None:
        gate = ({"placeholders"}, {"placeholder-code|A.kt"})
        engine = ({"placeholders"}, {"placeholder-code|B.kt"})
        self.assertEqual((["placeholder-code|A.kt"], ["placeholder-code|B.kt"], []), agreement.compare(gate, engine))


if __name__ == "__main__":
    unittest.main()

"""SD12-AF-06 red-first: unused imports the range adds fail the gate; used ones and older ones do not."""
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import test_anti_fake  # noqa: E402
import unused_imports  # noqa: E402


class UnusedImportsTest(test_anti_fake.GateTest):
    def setUp(self) -> None:
        super().setUp()
        unused_imports._REEXPORTS = None

    def test_names_per_language(self) -> None:
        kt = "package a\n\nimport x.Used\nimport x.Unused\nimport x.getValue\nimport x.Linked\n\n/** see [Linked] */\nval v by lazy { Used() }\nval s = \"\"\"\nimport y.InString\n\"\"\"\n"
        self.assertEqual([(4, "Unused")], unused_imports.unused("A.kt", kt))
        ts = "import { A, B as C, type D } from './m';\nimport E from 'e';\nexport const f = (x: D) => `${A}` + E;\n"
        self.assertEqual([(1, "C")], unused_imports.unused("a.ts", ts))
        py = "import os.path\nimport re\nfrom m import (a,\n    b as c)\n__all__ = ['c']\nprint(os.path.sep, a)\n"
        self.assertEqual([(2, "re")], unused_imports.unused("a.py", py))
        self.assertEqual([], unused_imports.unused("pkg/__init__.py", "from .m import thing\n"))

    def test_added_unused_import_fails_and_older_one_warns(self) -> None:
        self.write("src/main/kotlin/a/A.kt", "package a\n\nimport x.Old\n\nval v = 1\n")
        self.base = self.commit()
        self.write("src/main/kotlin/a/A.kt", "package a\n\nimport x.Old\nimport x.New\n\nval v = 1\n")
        self.commit()
        report = self.run_check(unused_imports)
        self.assertEqual(1, len(report.errors), report.errors)
        self.assertIn("`New`", report.errors[0])
        self.assertTrue(any("older unused" in w for w in report.warnings), report.warnings)

    def test_python_name_imported_to_hand_on_is_not_flagged(self) -> None:
        self.write("pkg/gateway.py", "from .errors import not_found\n")
        self.write("pkg/server.py", "from .gateway import not_found\nprint(not_found)\n")
        self.commit()
        self.assertEqual([], unused_imports.unused("pkg/gateway.py", "from .errors import not_found\n"))


if __name__ == "__main__":
    unittest.main()

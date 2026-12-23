/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.parser

import atropos.core.verification.charter.Charter
import kotlin.test.Test
import kotlin.test.assertEquals

@Charter(
    id = "CH-python-names-01",
    guards = ["SD12-AF-02"],
    statement = "If a Python file uses a name nobody defines, or a part of the standard library that does not exist, then that is said before the file is run.",
    hit = "The missing import is named with its line, and a file that works is left alone.",
    miss = "Code that must fail on its first call passes for finished, or working code is sent back.",
    reviewBy = "2027-06-23"
)
class PythonSourceCheckTest {
    private val check = PythonSourceCheck()

    @Test
    fun what_must_fail_when_it_is_reached_is_named_with_its_line() {
        mapOf(
            "def f():\n    return tally()" to "line 2: 'tally' is used but never imported or defined",
            "import unittest\nunittest.mock.patch('a')" to "line 2: 'unittest.mock' is used without 'import unittest.mock'",
            "import unittest as u\nu.StringIO()" to "line 2: the module 'unittest' has no 'StringIO'",
            "from collections import OrderDict" to "line 1: the module 'collections' has no 'OrderDict'",
            "class A:\n    def f(self):\n        return x\n\n\ny = [x for z in range(3)]" to "line 3: 'x' is used but never imported or defined",
            "def f(a, b=1):\n    return a\n\n\nf()" to "line 5: 'f' is called without 'a'",
            "def f(a, *, b):\n    return a\n\n\nf(1, 2, b=3)" to "line 5: 'f' is called with 2 values, but takes 1",
            "class A:\n    def f(self):\n        return self\n\n    @staticmethod\n    def g():\n        return self" to
                "line 7: 'self' is used but never imported or defined",
            "def f(:\n    pass" to "line 1: SyntaxError: invalid syntax"
        ).forEach { (code, fault) -> assertEquals(listOf(fault), check.faults(code), code) }
    }

    @Test
    fun what_can_work_is_left_alone() {
        listOf(
            "import os.path\nfrom unittest import mock\n\n\ndef f(a, *b, c=1, **d):\n    global e\n    e = os.getcwd()\n    return a, b, c, d, mock\n\n\nprint(e, __file__, __name__)",
            "try:\n    import tomllib\nexcept ImportError:\n    tomllib = None\ntry:\n    text = unicode\nexcept NameError:\n    text = str",
            "import signal\nif hasattr(signal, 'NOTHING'):\n    print(signal.NOTHING)",
            "from store import *\nkeep('a')",
            "import json\n\n\ndef f(json):\n    return json.anything",
            "with open('a') as f, open('b') as g:\n    if (n := f.read()):\n        print({k: v for k, v in zip(n, g)}, lambda q: q)",
            "def f(a, /, b, *c, d=1, **e):\n    return a\n\n\nf(1, 2, 3, x=4)\nf(1, b=2)\nf(*[1, 2])\nf(**{})",
            "def f(a):\n    return a\n\n\ndef g(f):\n    return f()\n\n\nf = g",
            "class A:\n    b = 1\n    c = b\n\n    def f(self):\n        return __class__, super(), 'ä'"
        ).forEach { code -> assertEquals(emptyList(), check.faults(code), code) }
    }
}

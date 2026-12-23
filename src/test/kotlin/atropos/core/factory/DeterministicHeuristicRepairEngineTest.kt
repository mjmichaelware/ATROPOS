/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.factory

import atropos.core.dag.DagNode
import atropos.core.dag.DagNodeAction
import atropos.core.policy.BoundedProcessRunner
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-rule-repair-01",
    guards = ["SD12-AF-02"],
    statement = "If a program is repaired by rule, then the project's own check passes with the repair, and without that the project stays as it was.",
    hit = "A missing import, colon or package marker and wrongly escaped quotes are repaired, and the check has passed on a copy first.",
    miss = "A change that proved nothing stays in the project, or a test is changed so that it passes.",
    reviewBy = "2027-06-23"
)
class DeterministicHeuristicRepairEngineTest {
    private val project: Path = Files.createTempDirectory("rule-repair-")

    /** Runs the step's Python in the copy it is given. */
    private val engine = DeterministicHeuristicRepairEngine { step, copy ->
        val run = BoundedProcessRunner().run(listOf("python3", "-c", step.actionPayload.orEmpty()), copy, 30_000L, 64 * 1024, 400)
        run.exitCode == 0
    }

    private fun write(path: String, text: String) {
        val file = project.resolve(path)
        Files.createDirectories(file.parent)
        Files.writeString(file, text)
    }

    private fun read(path: String): String = Files.readString(project.resolve(path))

    private fun repair(check: String, log: String): HeuristicRepairOutcome =
        engine.attemptDeterministicRepair(project, DagNode(id = "verify", label = "verify", action = DagNodeAction.RUN_COMMAND, actionPayload = check), log)

    @Test
    fun `a package without its marker gets one`() {
        write("pkg/module.py", "def hello(): return 'world'\n")
        val outcome = repair("import pkg; assert pkg.__file__", "AssertionError")
        assertEquals("RULE_MISSING_INIT_PY", outcome.ruleApplied)
        assertEquals(listOf("pkg/__init__.py"), outcome.patchedFiles)
        assertTrue(Files.exists(project.resolve("pkg/__init__.py")))
    }

    @Test
    fun `a missing import goes into the file the error names`() {
        write("other.py", "x = 1\n")
        write("script.py", "# what this is\nfrom __future__ import annotations\n\ndef here():\n    return os.getcwd()\n")
        val log = "Traceback (most recent call last):\n  File \"/copy/script.py\", line 5, in here\nNameError: name 'os' is not defined"
        val outcome = repair("import script; script.here()", log)
        assertEquals("RULE_MISSING_STDLIB_IMPORT", outcome.ruleApplied)
        assertEquals("# what this is\nfrom __future__ import annotations\nimport os\n\ndef here():\n    return os.getcwd()\n", read("script.py"))
        assertEquals("x = 1\n", read("other.py"))
    }

    @Test
    fun `quotes that were escaped once too often are read as quotes`() {
        write("calc.py", "def greet():\n    \\\"\\\"\\\"Greets.\\\"\\\"\\\"\n    return \\\"hello\\\"\n")
        assertEquals("RULE_SYNTAX", repair("import calc; assert calc.greet() == 'hello'", "verification failed").ruleApplied)
        assertEquals("def greet():\n    \"\"\"Greets.\"\"\"\n    return \"hello\"\n", read("calc.py"))
    }

    @Test
    fun `a forgotten colon is put in`() {
        write("calc.py", "def twice(n)\n    return n * 2\n")
        assertEquals("RULE_SYNTAX", repair("import calc; assert calc.twice(2) == 4", "SyntaxError: expected ':'").ruleApplied)
        assertEquals("def twice(n):\n    return n * 2\n", read("calc.py"))
    }

    @Test
    fun `what does not pass the check leaves the project as it was`() {
        val wrong = "def twice(n)\n    return n * 3\n"
        write("pkg/calc.py", wrong)
        val outcome = repair("import pkg.calc; assert pkg.calc.twice(2) == 4", "SyntaxError: expected ':'")
        assertFalse(outcome.repaired)
        assertEquals(wrong, read("pkg/calc.py"))
        assertEquals(listOf("pkg/calc.py"), GeneratedTree.all(project))
    }

    @Test
    fun `a test is not touched`() {
        val test = "def test_twice()\n    assert True\n"
        write("tests/test_calc.py", test)
        assertFalse(repair("import tests.test_calc", "SyntaxError: expected ':'").repaired)
        assertEquals(test, read("tests/test_calc.py"))
    }
}

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.orchestration

import atropos.core.dag.DagNode
import atropos.core.dag.DagNodeAction
import atropos.core.dag.DagNodeState
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@Charter(
    id = "CH-factory-repair-01",
    guards = ["SD12-AF-02", "SD12-RP-06"],
    statement = "If a program fails its check, then a repair changes exactly the lines it names, and a test only after a judge who cannot see the program ruled it wrong.",
    hit = "A long file keeps every line that was not named, and a test that demands something nobody asked for is written again.",
    miss = "A repair cuts a file short, rewrites a test to make itself pass, or lets a test be judged by whoever wants it gone.",
    reviewBy = "2027-06-23"
)
class RepairDialogueTest {
    private val project: Path = Files.createTempDirectory("repair-")
    private val request = waveRequest("Write a Python tool that adds two numbers. It says hello first.", project)
    private val asked = mutableListOf<String>()

    /** 3,000 lines, of which the last but one is wrong. */
    private var program = (1..2_998).joinToString("") { "V$it = $it\n" } + "def add(a, b):\n    return a - b\n"
    private val test = "from main import add\n\n\ndef test_adds():\n    assert add(2, 3) == 6\n"
    private val fix = edit("main.py", "    return a - b", "    return a + b")
    private val log = "x".repeat(9_000) + "\nFile \"main.py\", line 3000, in add\nAssertionError: 5 is not 6"

    private fun edit(path: String, now: String, then: String) = "--- EDIT: $path ---\n<<<<\n$now\n====\n$then\n>>>>\n"
    private fun write(path: String, text: String) = project.resolve(path).let { Files.createDirectories(it.parent); Files.writeString(it, text) }
    private fun read(path: String) = Files.readString(project.resolve(path))

    /** Answers with [answers] in turn, and with the last of them from then on. */
    private fun repair(vararg answers: String): RepairOutcome = repairBy { question, _ ->
        asked += question
        WaveAnswer.Text("a", answers[minOf(asked.size, answers.size) - 1])
    }

    private fun repairBy(model: WaveModel): RepairOutcome {
        write("main.py", program)
        write("tests/test_main.py", test)
        val step = DagNode(
            id = "node-verify", dagId = "d", label = "sh verify.sh", action = DagNodeAction.RUN_TEST, state = DagNodeState.FAILED,
            createdAt = Instant.now(), updatedAt = Instant.now(), metaFile = project.resolve("verify.json")
        )
        return RepairDialogue(model).repair(project, step, log, request)
    }

    @Test
    fun `a long file keeps every line that was not named`() {
        assertEquals(listOf("main.py"), repair(fix).files)
        assertEquals(program.replace("a - b", "a + b"), read("main.py"))
        assertContains(asked.single(), "It says hello first.")
        assertContains(asked.single(), "5 is not 6")
    }

    @Test
    fun `an answer that cannot be applied goes back with the reason`() {
        val outcome = repair(edit("main.py", "V1", "W1"), edit("main.py", "return a * b", "return 6"), fix)
        assertNull(outcome.problem)
        assertContains(asked[1], "occurs 1111 times in 'main.py'")
        assertContains(asked[2], "occurs 0 times in 'main.py'")
    }

    @Test
    fun `broken code is never written`() {
        val outcome = repair(edit("main.py", "    return a - b", "    return (a + b"))
        assertContains(outcome.problem.orEmpty(), "main.py")
        assertEquals(RepairDialogue.TRIES, asked.size)
        assertEquals(program, read("main.py"))
    }

    @Test
    fun `a file that was shown in part cannot be sent whole`() {
        program += "B = 1\n".repeat(10_000)
        val outcome = repair("--- FILE: main.py ---\nB = 1\n--- END FILE ---\n", fix)
        assertContains(asked[0], "=== main.py (only a part of it) ===")
        assertContains(asked[0], "return a - b")
        assertContains(asked[1], "'main.py' was not shown whole")
        assertNull(outcome.problem)
        assertEquals(program.replace("a - b", "a + b"), read("main.py"))
    }

    @Test
    fun `a repair does not change a test or the check`() {
        val outcome = repair(edit("tests/test_main.py", "== 6", "== -1") + "--- FILE: verify.sh ---\nexit 0\n--- END FILE ---\n")
        assertContains(outcome.problem.orEmpty(), "a repair does not change tests")
        assertContains(outcome.problem.orEmpty(), "'verify.sh' is not a file you may write")
        assertEquals(test, read("tests/test_main.py"))
        assertFalse(Files.exists(project.resolve("verify.sh")))
    }

    @Test
    fun `a test is written again after a judge who cannot see the program ruled it wrong`() {
        val better = test.replace("== 6", "== 5")
        val outcome = repair("TEST WRONG | tests/test_main.py | it wants 2 and 3 to make 6", "WRONG | 1 | two numbers are added", better)
        assertEquals(listOf("tests/test_main.py"), outcome.files)
        assertContains(read("tests/test_main.py"), better)
        assertEquals(program, read("main.py"))
        assertContains(asked[1], "== 6")
        assertFalse("a - b" in asked[1], "the judge saw the program")
        assertContains(read(RepairDialogue.RULINGS), "WRONG | tests/test_main.py")
    }

    @Test
    fun `a test stands unless it is ruled wrong for a reason that exists`() {
        val claim = "TEST WRONG | tests/test_main.py | too strict"
        val outcome = repair(claim, "RIGHT | 1 | adding is what was asked for", claim, "WRONG | 77 | made up", claim, "I think so")
        assertContains(outcome.problem.orEmpty(), "the test stands")
        assertEquals(6, asked.size)
        assertContains(asked[2], "adding is what was asked for")
        assertContains(asked[4], "passage 77, which does not exist")
        assertEquals(test, read("tests/test_main.py"))
        assertTrue(read(RepairDialogue.RULINGS).lines().filter { it.isNotEmpty() }.all { it.startsWith("STANDS") })
    }

    @Test
    fun `whoever cannot follow the form is asked for one thing at a time`() {
        program = "def add(a, b):\n    return a - b\n"
        val outcome = repair("Change the minus to a plus.", "FAULT | `main.py` | it subtracts", "```python\ndef add(a, b):\n    return a + b\n```")
        assertEquals(RepairOutcome("a", listOf("main.py")), outcome)
        assertEquals("def add(a, b):\n    return a + b", read("main.py").trimEnd())
        assertFalse("<<<<" in asked[1], "asked again for the form that was not understood")
        assertContains(asked[2], "it subtracts")
        assertContains(read(RepairDialogue.REFUSED), "Change the minus to a plus.")
    }

    @Test
    fun `asked one thing at a time, a test is still for the judge and a long file still not sent whole`() {
        val outcome = repair("hm", "- tests/test_main.py | it wants 6", "RIGHT | 1 | adding is what was asked for", "FAULT | other.py | no idea")
        assertContains(asked[3], "adding is what was asked for")
        assertContains(outcome.problem.orEmpty(), "names no file of the program")
        assertEquals(test, read("tests/test_main.py"))

        asked.clear()
        program += "B = 1\n".repeat(10_000)
        assertContains(repair("hm", "FAULT | main.py | it subtracts").problem.orEmpty(), "'main.py' is too long to be sent whole")
        assertEquals(program, read("main.py"))
    }

    @Test
    fun `several disputed tests are settled in one go`() {
        write("tests/test_more.py", "from main import add\n\n\ndef test_more():\n    assert add(1, 1) == 3\n")
        val outcome = repair(
            "TEST WRONG | tests/test_main.py | it wants 6\nTEST WRONG | tests/test_more.py | it wants 3",
            "WRONG | 1 | two numbers are added", test.replace("== 6", "== 5"),
            "WRONG | none | adding does not give 3", "from main import add\n\n\ndef test_more():\n    assert add(1, 1) == 2\n"
        )
        assertEquals(listOf("tests/test_main.py", "tests/test_more.py"), outcome.files)
        assertContains(asked[4], "it wants 3")
        assertContains(read("tests/test_more.py"), "add(1, 1) == 2")
    }

    @Test
    fun `without an answer nothing is changed and the reason is kept`() {
        val outcome = repairBy { _, _ -> WaveAnswer.Unavailable("offline") }
        assertEquals(RepairOutcome(null, emptyList(), "offline"), outcome)
        assertEquals(program, read("main.py"))
    }
}

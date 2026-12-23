/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.orchestration

import atropos.core.dag.DagNode
import atropos.core.dag.DagNodeAction
import atropos.core.dag.DagNodeState
import atropos.core.factory.ProjectLanguage
import atropos.core.factory.ProjectLanguageLayout
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

@Charter(
    id = "CH-test-form-01",
    guards = ["SD12-AF-05"],
    statement = "If a test file cannot work, or holds tests that the project's own check never runs, then that is said before anybody has to argue about it.",
    hit = "The author hears which test is never run and why, and a test that is proven broken is written again without a referee.",
    miss = "A file full of tests counts as tested although none of them ran, or a model has to guess why nothing happened.",
    reviewBy = "2027-06-23"
)
class TestFileCheckTest {
    private val project: Path = Files.createTempDirectory("test-form-")
    private val form = "tests are methods named test_... in a class based on unittest.TestCase"
    private val neverRun = "from main import add\n\n\ndef test_adds():\n    assert add(2, 3) == 5\n"
    private val works = "import unittest\n\nfrom main import add\n\n\nclass Adds(unittest.TestCase):\n    def test_adds(self):\n        self.assertEqual(add(2, 3), 5)\n"

    private fun write(path: String, text: String) = project.resolve(path).let { Files.createDirectories(it.parent); Files.writeString(it, text) }

    private fun pythonProject() =
        ProjectLanguageLayout.forLanguage(ProjectLanguage.PYTHON).foundation("tool").forEach { (path, text) -> write(path, text) }

    private fun faults(source: String, path: String = "tests/test_main.py") = TestFileCheck().faults(project, path, source)

    @Test
    fun `a test that the project's own check passes over is named`() {
        pythonProject()
        assertEquals(listOf("line 4: 'test_adds' is never run: $form"), faults(neverRun))
        assertEquals(listOf("line 1: the tests of 'T' are never run: $form"), faults("class T:\n    def test_a(self):\n        pass\n"))
        assertEquals(listOf("line 1: there is no test in this file: $form"), faults("print(1)\n"))
        val twice = "import unittest\n\n\nclass A(unittest.TestCase):\n    def test_a(self):\n        self.fail()\n\n    def test_a(self):\n        pass\n"
        assertEquals(listOf("line 5: 'test_a' is never run: line 8 defines the same name again"), faults(twice))
    }

    /** What a small model really sent: the program copied into the test, and a helper that unittest does not have. */
    @Test
    fun `a test that never touches the program is named, and so is what cannot be called`() {
        pythonProject()
        write("main.py", "def tally():\n    return 0\n")
        val copy = "import unittest\n\n\ndef tally():\n    return 0\n\n\nclass A(unittest.TestCase):\n    def test_a(self):\n" +
            "        with self.assertIOCapture():\n            tally(input='a')\n\n\nif __name__ == '__main__':\n    unittest.main()\n"
        assertEquals(
            listOf(
                "line 1: it never touches the program: import from main, or run it",
                "line 10: unittest.TestCase has no 'assertIOCapture'",
                "line 11: 'tally' takes no 'input'"
            ),
            faults(copy)
        )
        val runs = "import subprocess\nimport unittest\n\n\nclass A(unittest.TestCase):\n    def test_a(self):\n" +
            "        self.assertEqual(0, subprocess.run(['python3', 'main.py']).returncode)\n"
        assertEquals(emptyList(), faults(runs))
    }

    @Test
    fun `a test that is run is left alone`() {
        pythonProject()
        val mixin = "import unittest\n\n\nclass Base:\n    def test_a(self):\n        self.fail()\n\n\nclass A(Base, unittest.TestCase):\n    pass\n"
        val fromElsewhere = "from cases import Case\n\n\nclass A(Case):\n    def test_a(self):\n        self.fail()\n"
        listOf(works, mixin, fromElsewhere).forEach { assertEquals(emptyList(), faults(it), it) }
        assertEquals(emptyList(), faults("def make():\n    return 1\n", path = "tests/helpers.py"))
    }

    @Test
    fun `a project with another check decides for itself what a test is`() {
        write("verify.sh", "pytest\n")
        assertEquals(emptyList(), faults(neverRun))
        assertEquals(listOf("line 1: 'add' is used but never imported or defined"), faults("print(add(1, 2))\n"))
    }

    /** Another real one: ten tests, each reading its input from a file that does not exist. */
    @Test
    fun `a test that reads a file nobody wrote is named`() {
        pythonProject()
        write("main.py", "print(1)\n")
        write("tests/there.txt", "x")
        fun reading(line: String) = faults("import unittest\n\nimport main\n\n\nclass A(unittest.TestCase):\n    def test_a(self):\n        $line\n")
        val told = "line 8: it reads 'tests/in.txt', and nobody writes that file: put the input into the test"
        assertEquals(listOf(told), reading("self.assertEqual(main, open('tests/in.txt', 'r').read())"))
        assertEquals(listOf(told), reading("self.assertEqual(main, open('tests/in.txt', encoding='utf-8').read())"))
        assertEquals(emptyList(), reading("self.assertEqual(main, open('tests/there.txt').read())"))
        assertEquals(emptyList(), reading("open('tests/in.txt', 'w').write('x')"))
        assertEquals(emptyList(), reading("open('in.txt', 'w').write('x'); open('in.txt').read()"))
    }

    @Test
    fun `the author is told the form and gets a test back that would never run`() {
        pythonProject()
        val asked = mutableListOf<String>()
        val result = WaveFileAuthor { question, _ ->
            asked += question
            WaveAnswer.Text("a", if (asked.size == 1) neverRun else works)
        }.write("tests/test_main.py", "Tests of what was asked for", "node-test", project, waveRequest("a Python tool that adds two numbers", project))
        assertEquals(true, result.success)
        assertContains(asked[0], "Plain functions are never run.")
        assertContains(asked[0], "subprocess.run([sys.executable, \"main.py\"], input=")
        assertContains(asked[1], "'test_adds' is never run")
        assertContains(Files.readString(project.resolve("tests/test_main.py")), "class Adds(unittest.TestCase)")
    }

    @Test
    fun `a broken test is written again without a claim or a referee`() {
        pythonProject()
        val program = "def add(a, b):\n    return a + b\n"
        write("main.py", program)
        write("tests/test_main.py", neverRun)
        val asked = mutableListOf<String>()
        val step = DagNode(
            id = "node-verify", dagId = "d", label = "sh verify.sh", action = DagNodeAction.RUN_TEST, state = DagNodeState.FAILED,
            createdAt = Instant.now(), updatedAt = Instant.now(), metaFile = project.resolve("verify.json")
        )
        val outcome = RepairDialogue { question, _ -> asked += question; WaveAnswer.Text("a", works) }
            .repair(project, step, "Ran 0 tests in 0.000s", waveRequest("a Python tool that adds two numbers", project))
        assertEquals(RepairOutcome("a", listOf("tests/test_main.py")), outcome)
        assertEquals(1, asked.size)
        assertContains(asked.single(), "'test_adds' is never run")
        assertFalse("referee" in asked.single())
        assertContains(Files.readString(project.resolve("tests/test_main.py")), "class Adds(unittest.TestCase)")
        assertEquals(program, Files.readString(project.resolve("main.py")))
        assertContains(Files.readString(project.resolve(RepairDialogue.RULINGS)), "BROKEN | tests/test_main.py")
    }
}

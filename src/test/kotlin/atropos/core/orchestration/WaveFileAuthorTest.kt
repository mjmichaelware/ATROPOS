/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.orchestration

import atropos.core.factory.AppIntent
import atropos.core.factory.AppProjectSpec
import atropos.core.factory.FactoryConfidence
import atropos.core.factory.FactoryLineage
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

@Charter(
    id = "CH-factory-author-01",
    guards = ["SD12-AF-02"],
    statement = "If a factory step writes a file, then the file holds what the model answered to this request, and without an answer there is no file.",
    hit = "The answer reaches the file character for character, whatever words the request contains, and the request reaches the model.",
    miss = "A file appears that nobody wrote for this request, or the words of the author are altered on the way.",
    reviewBy = "2027-06-23"
)
class WaveFileAuthorTest {
    private val project: Path = Files.createTempDirectory("author-")

    private fun write(prompt: String, path: String = "main.py", answer: (String) -> WaveAnswer): SynthesisResult =
        WaveFileAuthor { asked, _ -> answer(asked) }.write(path, "the program", "node-main", project, waveRequest(prompt, project))

    /** What the author wrote, without the line that names the request. */
    private fun written(path: String = "main.py"): String = Files.readString(project.resolve(path)).substringAfter('\n')

    @Test
    fun `the author's words reach the file unchanged`() {
        val source = "print(\"she said \\\"hi\\\"\")\npath = 'C:\\\\new\\\\table'\n"
        assertEquals(true, write("a greeting tool in Python") { WaveAnswer.Text("a", source) }.success)
        assertEquals(source, written())
        write("a greeting tool in Python") { WaveAnswer.Text("a", "```python\n$source```\n") }
        assertEquals(source, written())
    }

    @Test
    fun `a file that is written again names its request once`() {
        write("a greeting tool in Python") { WaveAnswer.Text("a", "print('hi')\n") }
        val shown = Files.readString(project.resolve("main.py"))
        write("a greeting tool in Python") { WaveAnswer.Text("a", shown) }
        assertEquals(shown, Files.readString(project.resolve("main.py")))
    }

    @Test
    fun `nobody to ask means no file`() {
        val result = write("a greeting tool in Python") { WaveAnswer.Unavailable("no key is set") }
        assertFalse(result.success)
        assertContains(result.message, "no key is set")
        assertFalse(Files.exists(project.resolve("main.py")))
    }

    @Test
    fun `an answer that was cut off is not written`() {
        assertFalse(write("a greeting tool in Python") { WaveAnswer.Text("a", "```python\nprint(1)\n") }.success)
        assertFalse(Files.exists(project.resolve("main.py")))
    }

    @Test
    fun `an answer that is not valid code is sent back with the reason`() {
        val asked = mutableListOf<String>()
        val result = write("a greeting tool in Python") {
            asked += it
            WaveAnswer.Text("a", if (asked.size == 1) "def greet(\n" else "def greet():\n    return 'hi'\n")
        }
        assertEquals(true, result.success)
        assertEquals("def greet():\n    return 'hi'\n", written())
        assertEquals(2, asked.size)
        assertContains(asked.last(), "SyntaxError")
        assertContains(asked.last(), "=== Your last answer ===\ndef greet(\n")
    }

    @Test
    fun `a name nobody defines is sent back with its line`() {
        val asked = mutableListOf<String>()
        write("a greeting tool in Python") {
            asked += it
            WaveAnswer.Text("a", if (asked.size == 1) "print(os.getcwd())\n" else "import os\nprint(os.getcwd())\n")
        }
        assertEquals("import os\nprint(os.getcwd())\n", written())
        assertContains(asked.last(), "line 1: 'os' is used but never imported or defined")
    }

    @Test
    fun `no word in a request brings up a ready-made program`() {
        listOf(
            "LinguaGraph, spaced repetition and grammar, in Python",
            "KryptonStore, a raft wal engine with 20 discrete modules, in Python"
        ).forEach { prompt ->
            var asked = ""
            write(prompt) { asked = it; WaveAnswer.Text("a", "answer = ${prompt.length}\n") }
            assertContains(asked, prompt)
            assertEquals("answer = ${prompt.length}\n", written())
            assertEquals(3, WaveNodeSynthesizer { _, _ -> WaveAnswer.Unavailable("not asked") }.synthesize(waveRequest(prompt, project)).nodes.size)
        }
    }

    @Test
    fun `a file outside the project is refused`() {
        assertFalse(write("a greeting tool in Python", "../outside.py") { WaveAnswer.Text("a", "x = 1\n") }.success)
        assertFalse(Files.exists(project.resolveSibling("outside.py")))
    }
}

internal fun waveRequest(prompt: String, project: Path, id: String = "r1"): WaveExecutionRequest = WaveExecutionRequest(
    requestId = id,
    prompt = prompt,
    projectSpec = AppProjectSpec(prompt = prompt, intent = AppIntent(name = "tool", kind = "cli", features = emptyList())),
    lineage = FactoryLineage(
        projectId = "p1", promptSha256 = "s", promptFingerprint = "f", promptSpans = "", researchSha256 = "r",
        researchDocument = "", promptDocument = prompt,
        confidence = FactoryConfidence(score = 100, breakdown = "", questions = emptyList())
    ),
    targetDirectory = project
)

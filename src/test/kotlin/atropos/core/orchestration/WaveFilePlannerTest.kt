/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.orchestration

import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-factory-plan-01",
    guards = ["SD12-AF-02"],
    statement = "If a request is broken down into files, then every sentence of it is answered by a file or by a stated reason, and the files can be written in order.",
    hit = "Nothing of the request is lost when it is cut up, and a plan that skips a sentence goes back with the number of that sentence.",
    miss = "A plan is accepted that is silent about part of the request, needs a file nobody writes, or goes round in a circle.",
    reviewBy = "2027-06-23"
)
class WaveFilePlannerTest {
    private val project: Path = Files.createTempDirectory("plan-")
    private val prompt = "Keep my notes, in Python. Let me search them. I grew up near a river."
    private val request = waveRequest(prompt, project)
    private val asked = mutableListOf<String>()

    private val good = """
        FILE | notes.py | stores and finds notes | needs: none | for: 1-2
        FILE | main.py | the command line | needs: notes.py | for: 1, 2
        FILE | tests/test_main.py | tests keeping and searching | needs: main.py | for: 1-2
        NONE | 3 | tells about the person
    """.trimIndent()

    /** Answers with [answers] in turn, and with the last of them from then on. */
    private fun nodes(vararg answers: String) = WaveNodeSynthesizer { question, _ ->
        asked += question
        WaveAnswer.Text("a", answers[minOf(asked.size, answers.size) - 1])
    }.synthesize(request).nodes

    @Test
    fun `cutting up a request loses nothing`() {
        val text = "# Notes\nI want this. It should\nremember me!\n\n1. Fast\n2. Small: 3.5 MB at most\n- quiet\n---\nWhy? Because."
        val passages = RequestPassages.of(text)
        assertEquals(text.filterNot(Char::isWhitespace), passages.joinToString("") { it.text }.filterNot(Char::isWhitespace))
        assertEquals((1..passages.size).toList(), passages.map { it.number })
        assertTrue(listOf("I want this.", "It should remember me!", "1. Fast", "Why?").all { wanted -> passages.any { it.text == wanted } }, "$passages")
    }

    @Test
    fun `a plan silent about a sentence goes back with its number`() {
        val nodes = nodes(good.lines().dropLast(1).joinToString("\n"), good)
        assertEquals(2, asked.size)
        assertContains(asked.last(), "no line mentions passages 3")
        assertEquals(listOf("notes.py", "main.py", "tests/test_main.py", "sh verify.sh"), nodes.map { it.actionPayload })
        assertEquals(listOf(nodes[0].id), nodes[1].dependencies)
        assertEquals(nodes.dropLast(1).map { it.id }, nodes.last().dependencies)
        assertEquals(mapOf(3 to "tells about the person"), WaveFilePlan.load(project)?.nothingToBuild)
    }

    @Test
    fun `a sentence left open twice is asked about on its own`() {
        val silent = good.replace("NONE | 3 | tells about the person", "NONE | [3]")
        nodes(silent, silent, "[3] | none | tells about the person")
        assertEquals(3, asked.size)
        assertContains(asked[1], "passages 3 are set aside without a reason")
        assertContains(asked[2], "[3] I grew up near a river.")
        assertFalse("Let me search them" in asked[2], "asked about more than the open passage")
        assertEquals(WaveFilePlan.parse(good), WaveFilePlan.load(project))

        asked.clear()
        nodes(silent, silent, "3 | `notes.py`, main.py | keep where it was written")
        assertEquals(listOf(true, true, false), WaveFilePlan.load(project)?.files?.map { 3 in it.passages })
    }

    @Test
    fun `a sentence nobody finds a file for is read by every author`() {
        nodes(good.replace("tells about the person", WaveFilePlan.REASON))
        assertEquals(3, asked.size)
        val plan = WaveFilePlan.load(project)
        assertTrue(plan!!.files.all { 3 in it.passages })
        assertEquals(emptyMap(), plan.nothingToBuild)
    }

    @Test
    fun `a plan that cannot be carried out is refused with the reason`() {
        mapOf(
            good.replace("needs: none", "needs: main.py") to "circle",
            good.replace("needs: none", "needs: store.py") to "'store.py', which is not planned",
            good.replace("notes.py", "../notes.py") to "not a file inside the project",
            good.replace("notes.py", "verify.sh") to "not a file inside the project",
            good.replace("main.py | the", "app.py | the").replace("needs: main.py", "needs: app.py") to "'main.py' is missing",
            good.replace("for: 1, 2", "for: some") to "does not follow the format",
            good.replace(" | needs: notes.py | for: 1, 2", "") to "a FILE line has five parts"
        ).forEach { (answer, reason) ->
            asked.clear()
            assertContains(assertFailsWith<IllegalStateException>(answer) { nodes(answer) }.message.orEmpty(), reason)
            assertEquals(WaveFilePlanner.TRIES, asked.size)
        }
        assertFalse(Files.exists(project.resolve(".atropos/plan")))
    }

    @Test
    fun `a plan in a slightly different hand is the same plan`() {
        assertEquals(WaveFilePlan.parse(good), WaveFilePlan.parse(WaveFilePlan.FORMS.joinToString("\n") + "\n$good"))
        val other = """
            - FILE | `notes.py` | stores and finds notes | for: [1-2]
            - FILE | main.py | the command line | needs: [notes.py] | [1, 2]
            - FILE | tests/test_main.py | tests keeping and searching | `main.py` | for: 1 - 2
            - NONE | [3] | tells about the person
        """.trimIndent()
        assertEquals(WaveFilePlan.parse(good), WaveFilePlan.parse(other))
    }

    @Test
    fun `a file is written from its own passages`() {
        var brief = ""
        val synthesizer = WaveNodeSynthesizer { question, _ ->
            WaveAnswer.Text("a", if ("Plan the files" in question) good else "x = 1\n".also { brief = question })
        }
        val first = synthesizer.synthesize(request).nodes.first()
        assertTrue(synthesizer.synthesizeNode(first, project, request).success)
        val own = brief.substringAfter("=== The passages this file answers ===").substringBefore("===")
        assertEquals("[1] Keep my notes, in Python.\n[2] Let me search them.", own.trim())
        assertContains(brief, "main.py: the command line")
    }

    @Test
    fun `every sentence of a long document is asked about once`() {
        val long = waveRequest((1..900).joinToString(" ") { "The Python tool must do thing number $it well." }, project)
        val seen = mutableListOf<Int>()
        WaveNodeSynthesizer { question, _ ->
            asked += question
            val numbers = Regex("""(?m)^\[(\d+)]""").findAll(question.substringAfter("=== Passages ===")).map { it.groupValues[1].toInt() }.toList()
            seen += numbers
            val span = "${numbers.first()}-${numbers.last()}"
            WaveAnswer.Text("a", "FILE | main.py | does it | needs: | for: $span\nFILE | tests/test_main.py | tests it | needs: main.py | for: $span")
        }.synthesize(long)
        assertTrue(asked.size > 1)
        assertEquals((1..900).toList(), seen)
        assertEquals((1..900).toSet(), WaveFilePlan.load(project)?.files?.first()?.passages)
    }
}

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.factory

import atropos.core.orchestration.WaveAnswer
import atropos.core.orchestration.WaveExecutionResult
import atropos.core.orchestration.WaveModel
import atropos.core.orchestration.waveRequest
import atropos.core.specgraph.CompletionReport
import atropos.core.specgraph.DocumentNotRead
import atropos.core.specgraph.foundAtom
import atropos.core.specgraph.reportOf
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-factory-completion-01",
    guards = ["SD12-AF-07"],
    statement = "If a program is handed over, then it was held against the request, and what is missing was built or is named.",
    hit = "A missing part is added and checked again, and an addition that breaks the program is taken back.",
    miss = "A program is handed over as complete although a part of the request is missing, or a repair leaves it broken.",
    reviewBy = "2027-06-23"
)
class FactoryCompletionTest {

    private val project: Path = Files.createTempDirectory("factory-completion-").resolve("tool")
    private val request = waveRequest("a tool that adds and subtracts", project)
    private val adds = "def add(a, b):\n    return a + b\n"
    private val both = adds + "\n\ndef subtract(a, b):\n    return a - b\n"
    private var asked = 0

    init {
        Files.createDirectories(project)
        Files.writeString(project.resolve("main.py"), adds)
    }

    /** A program is handed over only while it still adds; that is its own check here. */
    private fun deliver(): GeneratedAppProject {
        val source = Files.readString(project.resolve("main.py"))
        check("return a + b" in source) { "its own check failed" }
        return GeneratedAppProject("$project", request.projectSpec, GeneratedTree.files(project), "", source.length.toString(), "main", "", "")
    }

    private fun held(): CompletionReport {
        val source = Files.readString(project.resolve("main.py"))
        return reportOf(foundAtom("It adds."), foundAtom("It subtracts.", if ("def subtract" in source) "kept" else "missing"))
    }

    private fun finish(answer: String, hold: () -> CompletionReport = ::held): FinishedProject {
        val model = WaveModel { _, _ -> asked++; WaveAnswer.Text("somebody", answer) }
        return FactoryCompletion({ _, _ -> deliver() }, { _, _ -> hold() }, model).finish(request, WaveExecutionResult(success = true, artifactPath = project))
    }

    private fun file(source: String) = "--- FILE: main.py ---\n$source--- END FILE ---\n"

    @Test
    fun `a missing part is added, checked and handed over`() {
        val finished = finish(file(both))
        assertContains(Files.readString(project.resolve("main.py")), "def subtract")
        assertEquals(both.length.toString(), finished.project.commitId)
        assertContains(finished.note, "2 of 2")
        assertContains(Files.readString(project.resolve(FactoryCompletion.REPORT)), "COMPLETE")
    }

    @Test
    fun `an addition that breaks the program is taken back and the gap is named`() {
        val finished = finish(file(both.replace("return a + b", "return b")))
        assertEquals(adds, Files.readString(project.resolve("main.py")))
        assertEquals(adds.length.toString(), finished.project.commitId)
        assertContains(finished.note, "missing: It subtracts.")
    }

    @Test
    fun `an addition that brings nothing ends the work`() {
        val finished = finish(file("$adds# subtracting comes later\n"))
        assertEquals(1, asked)
        assertEquals(adds, Files.readString(project.resolve("main.py")))
        assertContains(finished.note, "1 missing")
    }

    @Test
    fun `without a check the program is handed over as unchecked`() {
        val finished = finish(file(both)) { throw DocumentNotRead("no model is set up") }
        assertEquals(0, asked)
        assertContains(finished.note, "not held against the request: no model is set up")
        assertFalse(Files.exists(project.resolve(FactoryCompletion.REPORT)))
    }

    @Test
    fun `what only the owner can decide is asked and not built`() {
        val finished = finish(file(both)) { reportOf(foundAtom("It adds."), questions = listOf("round up or down?")) }
        assertEquals(0, asked)
        assertContains(finished.note, "for you to decide: round up or down?")
        assertTrue("NOT COMPLETE" in Files.readString(project.resolve(FactoryCompletion.REPORT)))
    }
}

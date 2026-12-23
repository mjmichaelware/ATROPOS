/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.synthesis

import atropos.core.dag.DagNode
import atropos.core.dag.DagNodeAction
import atropos.core.orchestration.WaveAnswer
import atropos.core.orchestration.waveRequest
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

@Charter(
    id = "CH-atom-worker-01",
    guards = ["SD12-AF-02"],
    statement = "If a worker says that a step is done, then the files of that step were written by an author and are on disk.",
    hit = "The file an author sent is in the worktree and is named in the result.",
    miss = "A step counts as done although nobody wrote anything.",
    reviewBy = "2027-06-23"
)
class AtomSynthesisWorkerTest {
    private val project: Path = Files.createTempDirectory("atom-")
    private val request = waveRequest("A Python tool that counts words.", project)

    private fun step(vararg outputs: String) = DagNode(
        id = "count", label = "counts words", action = DagNodeAction.CREATE_FILE, actionPayload = "count.py", expectedOutputs = outputs.toList()
    )

    @Test
    fun a_step_is_done_when_its_files_were_written() {
        val worker = AtomSynthesisWorker { _, _ -> WaveAnswer.Text("a", "```python\nprint(1)\n```") }
        val done = worker.synthesize(step("count.py"), project, request)
        assertEquals(NodeSynthesisResult("count", true, done.message, listOf("count.py")), done)
        assertContains(Files.readString(project.resolve("count.py")), "print(1)")

        val half = worker.synthesize(step("count.py", "words.py"), project, request)
        assertEquals(NodeSynthesisResult("count", false, "not written: words.py"), half)
    }

    @Test
    fun a_step_nobody_answers_is_not_done() {
        val silent = AtomSynthesisWorker { _, _ -> WaveAnswer.Unavailable("no provider is there") }
        val result = silent.synthesize(step("count.py"), project, request)
        assertFalse(result.success)
        assertContains(result.message, "no provider is there")
        assertFalse(Files.exists(project.resolve("count.py")))
    }
}

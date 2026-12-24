/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.agent

import atropos.core.dag.DagDefinition
import atropos.core.dag.DagNode
import atropos.core.dag.DagStore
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
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@Charter(
    id = "CH-selfhost-intent-01",
    guards = ["SD12-AF-07"],
    statement = "If a goal that came from a document says it is done, then every demand of that document was found in what was built.",
    hit = "What is missing becomes the next steps, and it ends when nothing is missing or when a round brought nothing.",
    miss = "A goal is complete because its steps ended, although the document asks for more than was built.",
    reviewBy = "2027-06-23"
)
class SelfHostIntentCheckTest {

    private val root: Path = Files.createTempDirectory("intent-check-")
    private val task = "implement @plan.md"

    init {
        Files.writeString(root.resolve("plan.md"), "First.\nSecond.\n")
    }

    private fun steps(vararg demands: String): DagDefinition = DagStore(root).createDag(
        "steps", demands.mapIndexed { index, demand -> DagNode(id = "step-${demands.size}-$index", label = demand, actionPayload = demand) }
    )

    private fun verdict(report: CompletionReport, steps: DagDefinition = steps("First.", "Second."), task: String = this.task) =
        SelfHostIntentCheck(root) { documents, built ->
            assertEquals("First.\nSecond.\n", documents.getValue("plan.md"))
            assertEquals(root, built)
            report
        }.check(task, steps)

    @Test
    fun `it is done when everything was found`() {
        assertContains(assertIs<SelfHostIntentVerdict.Met>(verdict(reportOf(foundAtom("First."), foundAtom("Second.")))).evidence.orEmpty(), "2 of 2")
    }

    @Test
    fun `what is missing stays open, and a round that brought nothing is told apart`() {
        val nearer = assertIs<SelfHostIntentVerdict.Open>(verdict(reportOf(foundAtom("First."), foundAtom("Second.", "missing"))))
        assertEquals(listOf("Second."), nearer.demands.map { it.statement })
        assertTrue(nearer.closer)
        assertFalse(assertIs<SelfHostIntentVerdict.Open>(verdict(reportOf(foundAtom("First.", "missing"), foundAtom("Second.", "partly")))).closer)
        val undone = verdict(reportOf(foundAtom("First.", "broken"), foundAtom("Second.")), steps("Second."))
        assertFalse(assertIs<SelfHostIntentVerdict.Open>(undone).closer)
    }

    @Test
    fun `what only the owner can settle goes to the owner`() {
        val verdict = verdict(reportOf(foundAtom("First."), questions = listOf("which one stands?")))
        assertEquals(listOf("which one stands?"), assertIs<SelfHostIntentVerdict.ForTheOwner>(verdict).questions)
    }

    @Test
    fun `not checked is not done`() {
        val silent = SelfHostIntentCheck(root) { _, _ -> throw DocumentNotRead("no model is set up") }
        assertContains(assertIs<SelfHostIntentVerdict.NotChecked>(silent.check(task, steps("First."))).reason, "no model is set up")
        assertIs<SelfHostIntentVerdict.NotChecked>(verdict(reportOf()))
    }

    @Test
    fun `a goal without a document is its steps`() {
        val nobody = SelfHostIntentCheck(root) { _, _ -> error("there is nothing to compare") }
        assertNull(assertIs<SelfHostIntentVerdict.Met>(nobody.check("tidy up", steps("First."))).evidence)
    }
}

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.agent

import atropos.core.AtroposRepoRootLocator
import atropos.core.factory.SpecGraphAtomizer
import atropos.core.orchestration.WaveAnswer
import atropos.core.policy.BoundedProcessRunner
import atropos.core.specgraph.DocumentNotRead
import atropos.core.specgraph.DocumentReader
import atropos.core.specgraph.FoundrySteps
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The real Foundry, started and asked the way a goal does it. Only the model is replaced. */
@Charter(
    id = "CH-selfhost-document-02",
    guards = ["SD12-AF-02"],
    statement = "If a long document is given to a goal as text, then the real Foundry checks every answer about it before one step is planned.",
    hit = "The document reaches the reader whole, and the steps are what the reader and the witness agreed on.",
    miss = "The document is cut, or steps appear although no answer passed the check.",
    reviewBy = "2027-06-23"
)
class SelfHostDocumentPlanIntegrationTest {
    private val foundry: Path = AtroposRepoRootLocator.resolve().resolve("apps/specgraph-foundry")
    private val workspace: Path = Files.createTempDirectory("atropos-e2e")

    /** Longer than any instruction, and what it asks for stands at the very end as well. */
    private val document = "Notes of the garden shop.\n" + (1..60).joinToString("") { "Shelf $it stands by the wall and holds small pots.\n" } +
        "The till must print a receipt.\nThe last line of all must be read too.\n"

    private fun plan(answer: (String) -> WaveAnswer): SelfHostDocumentPlan.Atomized? {
        val reader = DocumentReader(workspace, FoundrySteps({ _, prompt, _ -> answer(prompt) }, { foundry }))
        return SelfHostDocumentPlan(repoRoot = workspace, atomize = { root, source, fingerprint ->
            SpecGraphAtomizer { _, text -> reader.read(text) }.atomizeToRecords(root, source, fingerprint)
        }).atomize("shg-e2e", document)
    }

    /** Answers in the right form and understands nothing: "must" makes a demand. */
    private fun standIn(prompt: String): WaveAnswer {
        val said = BoundedProcessRunner().run(
            command = listOf("python3", "-S", "-B", "tests/stand_in.py"), directory = foundry, timeoutMillis = 60_000,
            maxOutputBytes = 1_000_000, maxOutputLines = 20_000,
            environment = mapOf("PYTHONPATH" to "${foundry.resolve("src")}"), standardInput = prompt.toByteArray()
        )
        return if (said.exitCode == 0) WaveAnswer.Text("somebody", said.stdout) else WaveAnswer.Unavailable(said.stderr)
    }

    @Test
    fun a_document_in_the_prompt_is_read_to_its_last_line() {
        val plan = assertNotNull(plan(::standIn))
        assertEquals(listOf("The till must print a receipt.", "The last line of all must be read too."), plan.atoms.map { it.statement })
        assertEquals(listOf("L62-L62", "L63-L63"), plan.atoms.map { it.sourceCoordinates })
        assertTrue(plan.evidenceLine.startsWith("PASS:"), plan.evidenceLine)
        assertContains(plan.evidenceLine, "independent=false")
    }

    @Test
    fun answers_that_do_not_hold_up_give_no_steps() {
        val refused = assertFailsWith<DocumentNotRead> { plan { WaveAnswer.Text("somebody", "Sure! It asks for a nice shop.") } }
        assertContains(refused.message.orEmpty(), "not read")
    }
}

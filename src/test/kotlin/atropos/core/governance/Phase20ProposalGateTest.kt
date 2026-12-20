/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.governance

import atropos.core.verification.charter.Charter
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@Charter(
    id = "CH-proposal-gate-01",
    guards = ["SD12-RP-06"],
    statement = "If a change proposal targets a governance root (the agent contract, the ledger, the requirements registry), then the proposal gate must refuse to act on it alone and require human review.",
    hit = "A proposal touching a protected path is refused pending human review while one touching ordinary code is permitted.",
    miss = "A proposal that rewrites a governance root is permitted without review.",
    reviewBy = "2027-06-20"
)
class Phase20ProposalGateTest {

    @Test
    fun `refuses proposals modifying protected governance files without human review`() {
        val tempDir = Files.createTempDirectory("proposal-gate-test")
        val gate = Phase20ProposalGate(tempDir)

        val badProposal = ChangeProposal(
            proposalId = "p-1",
            authorAgentId = "agent-alpha",
            rationale = "Self-modify AGENTS.md rules",
            targetPaths = listOf("AGENTS.md"),
            patchDiff = "+ modified law"
        )

        val evalBad = gate.evaluateProposal(badProposal)
        assertFalse(evalBad.isPermitted)
        assertTrue(evalBad.requiresHumanReview)
        assertNotNull(evalBad.rejectionReason)

        val goodProposal = ChangeProposal(
            proposalId = "p-2",
            authorAgentId = "agent-alpha",
            rationale = "Fix bug in parser",
            targetPaths = listOf("src/main/kotlin/Parser.kt"),
            patchDiff = "+ fix"
        )
        val evalGood = gate.evaluateProposal(goodProposal)
        assertTrue(evalGood.isPermitted)
        assertFalse(evalGood.requiresHumanReview)

        val approved = gate.approveProposal("p-1", "sig-operator-hex")
        assertTrue(approved)

        tempDir.toFile().deleteRecursively()
    }
}

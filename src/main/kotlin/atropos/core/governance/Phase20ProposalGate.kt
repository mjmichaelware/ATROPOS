/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.governance

import atropos.core.registry.RequirementsRegistry
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import atropos.core.integration.McpEvidenceAndAuthorityPolicy

data class ChangeProposal(
    val proposalId: String,
    val authorAgentId: String,
    val rationale: String,
    val targetPaths: List<String>,
    val patchDiff: String
)

data class ProposalEvaluation(
    val isPermitted: Boolean,
    val requiresHumanReview: Boolean,
    val rejectionReason: String?
)

class Phase20ProposalGate(
    val repoRoot: Path,
    val policyEnforcer: McpEvidenceAndAuthorityPolicy = McpEvidenceAndAuthorityPolicy(repoRoot),
    val challengeGate: DecoupledHumanInTheLoopChallengeGate = DecoupledHumanInTheLoopChallengeGate(),
    private val registry: () -> RequirementsRegistry? = { runCatching { RequirementsRegistry.load() }.getOrNull() }
) {
    private val approvals = ConcurrentHashMap<String, String>()

    fun evaluateProposal(proposal: ChangeProposal): ProposalEvaluation {
        val protectedPaths = setOf(
            "AGENTS.md",
            "SWARM.md",
            "docs/source/",
            "src/main/resources/atropos/registry/",
            ".atropos/ledger",
            ".git"
        )

        val touchesProtected = proposal.targetPaths.any { path ->
            val norm = path.replace('\\', '/').trim().trimStart('/')
            protectedPaths.any { p -> norm == p || norm.startsWith(p) }
        }

        // SD12-RP-01: a proposal may only argue from requirements the registry knows.
        val cited = REQUIREMENT_ID.findAll(proposal.rationale).map { it.value }.toList()
        if (cited.isNotEmpty()) {
            val unknown = registry()?.unresolved(cited) ?: cited
            if (unknown.isNotEmpty()) {
                return ProposalEvaluation(
                    isPermitted = false,
                    requiresHumanReview = false,
                    rejectionReason = "Proposal cites requirement(s) the registry does not hold: ${unknown.joinToString(", ")}"
                )
            }
        }

        if (touchesProtected) {
            return ProposalEvaluation(
                isPermitted = false,
                requiresHumanReview = true,
                rejectionReason = "Separation-of-Duties: Proposal touches protected governance root. Requires human operator cryptographic approval."
            )
        }

        return ProposalEvaluation(
            isPermitted = true,
            requiresHumanReview = false,
            rejectionReason = null
        )
    }

    fun approveProposal(proposalId: String, operatorSignature: String): Boolean {
        if (operatorSignature.isBlank()) return false
        approvals[proposalId] = operatorSignature
        policyEnforcer.appendToLedger(
            toolName = "proposal_approval",
            callerId = "operator",
            payload = """{"proposalId":"$proposalId","signature":"$operatorSignature"}"""
        )
        return true
    }

    companion object {
        private val REQUIREMENT_ID = Regex("""\bSD\d+-[A-Z]{1,4}\d?-\d{2,3}\b""")
    }
}

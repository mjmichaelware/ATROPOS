/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.cli.commands

import atropos.core.auditor.AuditorService
import atropos.core.auditor.auditCharters
import atropos.core.auditor.auditTree
import atropos.core.auditor.triageTests
import atropos.core.auditor.whereIs
import atropos.core.territory.TerritoryService
import atropos.core.verification.SignOff

/**
 * `/auditor` — Phase 15 territory audit.
 *
 * `run` audits and then reports; the bare command reports what the last run
 * found. Keeping the two distinct matters because reading a stale report is a
 * legitimate thing to want, and making every look-up re-audit would mean the
 * operator can never see what a previous run concluded.
 */
class AuditorCommandHandler(
    private val auditor: AuditorService = AuditorService(),
    private val territoryService: TerritoryService = TerritoryService()
) {
    fun handle(args: List<String>): String {
        if (args.firstOrNull() == "signoff") return signOff(args.drop(1))
        if (args.firstOrNull() == "where") {
            val query = args.getOrNull(1) ?: return "usage: /auditor where <atom-id|path|symbol|law>"
            val hit = auditor.whereIs(query) ?: return "No authority record for $query"
            return "${hit.record.id} (${hit.record.kind}) ${hit.record.title}\n  tree: ${hit.treePath.joinToString(" > ")}" +
                if (hit.babysitters.isEmpty()) "" else "\n  babysitters: ${hit.babysitters.joinToString()}"
        }
        if (args.firstOrNull() == "triage") {
            val decisions = auditor.triageTests()
            val counts = decisions.groupingBy { it.verdict }.eachCount()
            return "Triage: ${decisions.size} test file(s) " + counts.entries.joinToString(", ") { "${it.key}=${it.value}" }
        }
        if (args.firstOrNull() == "run") {
            auditor.auditTerritories(territoryService.getAll())
            auditor.auditCharters()
            auditor.auditTree()
        }
        return "Auditor: ${auditor.report().summary}"
    }

    /**
     * `/auditor signoff <subject> <author> <authorRole> <approver> <approverRole> [--watched] [risk ...]`
     * SD12-TT-11: records an approval and reports whether it counts as independent.
     */
    private fun signOff(args: List<String>): String {
        if (args.size < 5) return "usage: /auditor signoff <subject> <author> <authorRole> <approver> <approverRole> [--watched] [--no-risk-checklist] [risk ...]"
        val flags = args.drop(5)
        val signOff = SignOff(
            subject = args[0], author = args[1], authorRole = args[2], approver = args[3], approverRole = args[4],
            watchedBuild = "--watched" in flags, approved = true,
            risksNamed = flags.filterNot { it.startsWith("--") },
            noRiskChecklistComplete = "--no-risk-checklist" in flags
        )
        val decision = auditor.blockPromotion(auditor.report(), claimedBy = signOff.author, auditedBy = signOff.approver, signOff = signOff)
        val reasons = decision.blockingFindings.filter { it.check == "sign-off-independence" }.map { it.evidence }
        return if (reasons.isEmpty()) "Sign-off for ${signOff.subject}: independent" else "Sign-off for ${signOff.subject} refused: ${reasons.joinToString("; ")}"
    }
}

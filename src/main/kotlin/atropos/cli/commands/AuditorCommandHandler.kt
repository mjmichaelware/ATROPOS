/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.cli.commands

import atropos.core.auditor.AuditorService
import atropos.core.auditor.auditCharters
import atropos.core.auditor.auditTree
import atropos.core.auditor.triageTests
import atropos.core.auditor.whereIs
import atropos.core.auditor.auditClaims
import atropos.core.auditor.auditParents
import atropos.core.auditor.auditUx
import atropos.core.auditor.auditReachability
import atropos.core.auditor.auditShamProbes
import atropos.core.auditor.auditFormulas
import atropos.core.auditor.auditRegistry
import atropos.core.auditor.assignBabysitters
import atropos.core.verification.oversight.OversightLedger
import atropos.core.auditor.proposeClaimLinks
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
    private val oversightLedger: OversightLedger = OversightLedger(),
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
        if (args.firstOrNull() == "claims") {
            if (args.getOrNull(1) == "propose") {
                val id = args.getOrNull(2) ?: return "usage: /auditor claims propose <claim-id> <proposer-role>"
                val role = args.getOrNull(3) ?: return "usage: /auditor claims propose <claim-id> <proposer-role>"
                val links = auditor.proposeClaimLinks(id, role)
                return "Candidates for $id (unconfirmed; another role must confirm):\n" +
                    links.joinToString("\n") { "  ${it.evidence} ${it.target}" }.ifEmpty { "  none" }
            }
            val findings = auditor.auditClaims()
            return "Prose claims: ${findings.size} open item(s)\n" + findings.joinToString("\n") { "  [${it.severity}] ${it.message}" }
        }
        if (args.firstOrNull() == "drills") {
            val findings = auditor.auditParents()
            return "Parent duties and drills:\n" + findings.joinToString("\n") { "  [${it.severity}] ${it.message}" }
        }
        if (args.firstOrNull() == "babysitters") {
            val node = args.getOrNull(1) ?: return "usage: /auditor babysitters <node-id> <commit-sha>"
            val sha = args.getOrNull(2) ?: return "usage: /auditor babysitters <node-id> <commit-sha>"
            val drawn = auditor.assignBabysitters(node, sha, oversightLedger)
            return "Overseers for $node at ${sha.take(12)}:\n" +
                drawn.joinToString("\n") { "  ${it.overseer} (shares ${it.shared.take(3).joinToString()})" }.ifEmpty { "  none share resources with $node" }
        }
        if (args.firstOrNull() == "ux") {
            val findings = auditor.auditUx()
            return "Human-factors budgets:\n" + findings.joinToString("\n") { "  [${it.severity}] ${it.check} ${it.message}" }
        }
        if (args.firstOrNull() == "sham") {
            val findings = auditor.auditShamProbes()
            return "Sham probes:\n" + findings.joinToString("\n") { "  [${it.severity}] ${it.file} ${it.message}" }
        }
        if (args.firstOrNull() == "registry") {
            val findings = auditor.auditRegistry()
            return "Requirements registry:\n" + findings.takeLast(40).joinToString("\n") { "  [${it.severity}] ${it.file ?: ""} ${it.message}" }
        }
        if (args.firstOrNull() == "formulas") {
            val implementer = args.getOrNull(1) ?: return "usage: /auditor formulas <implementer> [grader]"
            val findings = auditor.auditFormulas(grader = args.getOrNull(2) ?: "auditor", implementer = implementer)
            return "Formulas:\n" + findings.joinToString("\n") { "  [${it.severity}] ${it.file} ${it.message}" }
        }
        if (args.firstOrNull() == "reach") {
            val findings = auditor.auditReachability(args.drop(1).toSet())
            val unreachable = findings.filter { it.severity != atropos.core.auditor.AuditSeverity.PASS }
            return "Reachability: ${unreachable.size} unreachable file(s)\n" + unreachable.take(40).joinToString("\n") { "  [${it.severity}] ${it.file}" }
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

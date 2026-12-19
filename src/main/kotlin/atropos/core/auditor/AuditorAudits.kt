// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.auditor

import atropos.core.governance.records.GovernanceRecords
import atropos.core.verification.CheckQuality
import atropos.core.verification.charter.CharterRegistry
import atropos.core.verification.tree.AtomAuthorityIndex
import atropos.core.verification.tree.AuthorityHit
import atropos.core.verification.tree.TreeOwnership
import atropos.core.verification.tree.VerificationTree
import atropos.core.verification.triage.TestTriageRunner
import atropos.core.verification.triage.TriageDecision

/*
 * SD12 audits run by the Auditor role. Kept beside AuditorService rather than inside it so each
 * file stays under the 350-line soft cap; every result is added to the same auditor report.
 */

/** SD12-TT-02: every test in the repository must carry a usable charter. */
fun AuditorService.auditCharters(): List<AuditFinding> = record(CharterAudit.audit(auditRoot))

/** SD12-TT-04: the purpose tree must obey its span rules and own every production file. */
fun AuditorService.auditTree(): List<AuditFinding> = record(TreeAudit.audit(auditRoot))

/** SD12-TT-03: verdict for every existing test, shipped to the data center. */
fun AuditorService.triageTests(): List<TriageDecision> = TestTriageRunner(auditRoot).run()

/** SD12-TT-07: a check below 90% sensitivity or specificity is refused the right to judge. */
fun AuditorService.judgeCheck(quality: CheckQuality): AuditFinding {
    val finding = AuditFinding(
        check = "check-quality",
        severity = if (quality.mayJudge) AuditSeverity.PASS else AuditSeverity.FAILURE,
        message = "${quality.checkId}: sensitivity ${quality.sensitivity ?: "unmeasured"}, " +
            "specificity ${quality.specificity ?: "unmeasured"}" + if (quality.mayJudge) "" else "; not allowed to judge code"
    )
    GovernanceRecords.sink.emit("CHECK_QUALITY", mapOf(
        "check" to quality.checkId, "sensitivity" to quality.sensitivity,
        "specificity" to quality.specificity, "may_judge" to quality.mayJudge))
    record(listOf(finding))
    return finding
}

/** SD12-TT-08: the authority index over the purpose tree and every charter in the repository. */
fun AuditorService.authorityIndex(babysittersOf: (String) -> List<String> = { emptyList() }): AtomAuthorityIndex? {
    val tree = VerificationTree.load(auditRoot) ?: return null
    return AtomAuthorityIndex.build(tree, TreeOwnership(tree, auditRoot), CharterRegistry.load(auditRoot), babysittersOf)
}

/** SD12-TT-08: resolves an atom ID, alias, law, path or symbol to its single authority record. */
fun AuditorService.whereIs(query: String): AuthorityHit? = authorityIndex()?.lookup(query)

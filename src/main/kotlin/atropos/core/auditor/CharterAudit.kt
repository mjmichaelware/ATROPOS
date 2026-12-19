// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.auditor

import atropos.core.verification.charter.CharterRegistry
import java.nio.file.Path

/**
 * SD12-TT-02. Audits test charters: every test must carry a usable charter, and charter IDs
 * must be unique. Uncharted tests are WARNING until the triage (SD12-TT-03) has charted the
 * legacy suite; a defective or duplicate charter is a FAILURE, because a wrong goal is worse
 * than a missing one.
 */
object CharterAudit {
    fun audit(repoRoot: Path): List<AuditFinding> {
        val census = CharterRegistry.load(repoRoot)
        val results = mutableListOf<AuditFinding>()
        for (charter in census.charters) {
            for (defect in CharterRegistry.defects(charter)) {
                results += AuditFinding(check = "charter-defect", severity = AuditSeverity.FAILURE,
                    file = charter.file, message = "${charter.scope}: $defect")
            }
        }
        for (id in census.duplicateIds) {
            results += AuditFinding(check = "charter-duplicate-id", severity = AuditSeverity.FAILURE,
                message = "charter id $id is used more than once")
        }
        if (census.uncharted.isNotEmpty()) {
            results += AuditFinding(check = "charter-missing", severity = AuditSeverity.WARNING,
                file = census.uncharted.first().file,
                message = "${census.uncharted.size} test(s) carry no charter",
                evidence = census.uncharted.take(20).joinToString("; ") { "${it.file}#${it.scope}" })
        }
        if (results.isEmpty()) {
            results += AuditFinding(check = "charter-census", severity = AuditSeverity.PASS,
                message = "${census.charters.size} charter(s), every test charted")
        }
        return results
    }
}

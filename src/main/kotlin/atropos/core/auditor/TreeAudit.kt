// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.auditor

import atropos.core.verification.tree.TreeOwnership
import atropos.core.verification.tree.VerificationTree
import java.nio.file.Path

/** SD12-TT-04. Reports span-rule violations and production files that serve no stated purpose. */
object TreeAudit {
    fun audit(repoRoot: Path): List<AuditFinding> {
        val tree = VerificationTree.load(repoRoot)
            ?: return listOf(AuditFinding(check = "purpose-tree", severity = AuditSeverity.FAILURE,
                message = "no purpose tree at ${VerificationTree.DEFAULT_PATH}"))
        val ownership = TreeOwnership(tree, repoRoot)
        val results = mutableListOf<AuditFinding>()
        tree.violations().forEach {
            results += AuditFinding(check = "purpose-tree", severity = AuditSeverity.FAILURE, message = it)
        }
        val unowned = ownership.unownedFiles()
        if (unowned.isNotEmpty()) results += AuditFinding(check = "purpose-tree-unowned", severity = AuditSeverity.FAILURE,
            file = unowned.first(), message = "${unowned.size} production file(s) are owned by no purpose node",
            evidence = unowned.take(20).joinToString("; "))
        val contested = ownership.contestedFiles()
        if (contested.isNotEmpty()) results += AuditFinding(check = "purpose-tree-contested", severity = AuditSeverity.FAILURE,
            file = contested.first(), message = "${contested.size} production file(s) have more than one owner")
        if (results.isEmpty()) results += AuditFinding(check = "purpose-tree", severity = AuditSeverity.PASS,
            message = "${tree.nodes.size} nodes own all ${ownership.productionFiles().size} production files; tree ${tree.fingerprint().take(12)}")
        return results
    }
}

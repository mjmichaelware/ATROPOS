// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.doctor

import atropos.core.doctor.reachability.ReachabilityGraph
import atropos.core.doctor.reachability.ReachabilityResult
import java.nio.file.Path

data class OrphanAuditSummary(
    val totalDeclarationsScanned: Int,
    val validSymbolsCount: Int,
    val orphanedSymbolsList: List<String>,
    val auditPassed: Boolean
)

/**
 * SD12-AF-03. Production files must be reachable through the call graph from a real entry
 * point. Before this atom the auditor returned "passed" with no orphans whatever the code
 * held; it now walks [ReachabilityGraph] across Kotlin, TypeScript and Python.
 *
 * [newFiles] are the files added in the current batch: any of them that is unreachable fails
 * the audit at once. Files that were already unreachable before the batch are reported as
 * orphans with one batch of grace; [graceExpired] lists those still unreachable after it.
 */
class ProductionSymbolOrphanAuditor(val repoRoot: Path) {
    fun analyse(): ReachabilityResult = ReachabilityGraph(repoRoot).analyse()

    fun auditSymbolCallers(newFiles: Set<String> = emptySet(), graceExpired: Set<String> = emptySet()): OrphanAuditSummary {
        val result = analyse()
        val blocking = result.unreachable.filter { it in newFiles || it in graceExpired }
        return OrphanAuditSummary(
            totalDeclarationsScanned = result.scanned,
            validSymbolsCount = result.reachable.size,
            orphanedSymbolsList = result.unreachable,
            auditPassed = blocking.isEmpty()
        )
    }

    /** The files among [newFiles] or [graceExpired] that no entry point reaches. */
    fun blocking(newFiles: Set<String>, graceExpired: Set<String> = emptySet()): List<String> =
        analyse().unreachable.filter { it in newFiles || it in graceExpired }
}

// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.oversight

import atropos.core.governance.records.GovernanceRecords

/** Why a failure that cites no charter is still worth a reviewer's time. */
enum class UnchartedCause { MISSING_CHARTER_OR_BAD_TEST }

/**
 * SD12-TT-09. A failure raised without citing any charter. It means either a charter is
 * missing or the test is bad; either way it goes to review and is recorded, never dropped.
 */
data class UnchartedFinding(val node: String, val raisedBy: String, val reason: String,
                            val cause: UnchartedCause = UnchartedCause.MISSING_CHARTER_OR_BAD_TEST) {
    companion object {
        fun from(v: Verdict): UnchartedFinding = UnchartedFinding(v.node, v.overseer, v.reason).also {
            GovernanceRecords.sink.emit("UNCHARTED_FINDING", mapOf("node" to it.node, "raised_by" to it.raisedBy, "reason" to it.reason))
        }
    }
}

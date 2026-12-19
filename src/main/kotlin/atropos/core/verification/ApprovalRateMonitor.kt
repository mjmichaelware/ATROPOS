// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification

import atropos.core.governance.records.GovernanceRecords
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/**
 * SD12-TT-11. A reviewer who approves everything is not reviewing. Tracks approval rates per
 * approver and selects approvals for spot re-audit. Decisions are shipped to the data center.
 */
class ApprovalRateMonitor(
    private val minimumReviews: Int = 20,
    private val suspiciousRate: Double = 0.95,
    private val reauditOneIn: Int = 10
) {
    private val reviews = mutableMapOf<String, Pair<Int, Int>>()

    @Synchronized
    fun record(signOff: SignOff) {
        val (approved, total) = reviews[signOff.approver] ?: (0 to 0)
        reviews[signOff.approver] = (approved + if (signOff.approved) 1 else 0) to (total + 1)
        GovernanceRecords.sink.emit("SIGN_OFF", mapOf(
            "subject" to signOff.subject, "author_role" to signOff.authorRole,
            "approver_role" to signOff.approverRole, "approved" to signOff.approved,
            "risks_named" to signOff.risksNamed.size, "spot_reaudit" to selectedForReaudit(signOff.subject)
        ))
    }

    @Synchronized
    fun approvalRate(approver: String): Double? {
        val (approved, total) = reviews[approver] ?: return null
        return if (total == 0) null else approved.toDouble() / total
    }

    /** True once an approver has enough reviews and approves at or above the suspicious rate. */
    @Synchronized
    fun isRubberStamping(approver: String): Boolean {
        val (_, total) = reviews[approver] ?: return false
        return total >= minimumReviews && (approvalRate(approver) ?: 0.0) >= suspiciousRate
    }

    /** Deterministic sample: the same subject is always (or never) re-audited, so it cannot be gamed by retrying. */
    fun selectedForReaudit(subject: String): Boolean {
        val digest = MessageDigest.getInstance("SHA-256").digest(subject.toByteArray(StandardCharsets.UTF_8))
        val value = ((digest[0].toInt() and 0xff) shl 8) or (digest[1].toInt() and 0xff)
        return value % reauditOneIn == 0
    }

    companion object {
        val shared = ApprovalRateMonitor()
    }
}

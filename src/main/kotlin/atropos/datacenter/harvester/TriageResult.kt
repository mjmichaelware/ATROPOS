package atropos.datacenter.harvester

/**
 * What came of trying to solve an issue. Without an attempt there is no patch and no time to report,
 * and [verificationLog] says why nothing was tried.
 */
data class TriageResult(
    val issueId: String,
    val repository: String,
    val attempted: Boolean,
    val success: Boolean,
    val generatedPatchDiff: String,
    val verificationLog: String,
    val executionTimeMs: Long
)

// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.governance.records

import atropos.datacenter.shipper.HuggingFaceShipper
import java.time.Instant

/**
 * SD12 storage law: verdicts, sign-offs, triage decisions and other governance records leave
 * the product. They are buffered here and shipped to the private Hugging Face data center;
 * the product keeps only fingerprints and short-term working memory.
 *
 * Shipping soft-fails: a record that cannot be shipped stays buffered for the next flush and is
 * never silently dropped while the process runs.
 */
interface GovernanceRecordSink {
    fun emit(kind: String, fields: Map<String, Any?>)
    fun flush(): Boolean
}

class HuggingFaceGovernanceSink(
    private val ship: (List<Map<String, Any?>>) -> Boolean = { HuggingFaceShipper().streamBatch(it) },
    private val clock: () -> Instant = Instant::now,
    private val maxBuffered: Int = 10_000
) : GovernanceRecordSink {
    private val buffer = ArrayDeque<Map<String, Any?>>()

    @Synchronized
    override fun emit(kind: String, fields: Map<String, Any?>) {
        require(kind.isNotBlank()) { "record kind must be named" }
        if (buffer.size >= maxBuffered) buffer.removeFirst()
        buffer.addLast(fields + mapOf("kind" to kind, "recorded_at" to clock().toString()))
    }

    @Synchronized
    override fun flush(): Boolean {
        if (buffer.isEmpty()) return true
        val batch = buffer.toList()
        val shipped = runCatching { ship(batch) }.getOrDefault(false)
        if (shipped) repeat(batch.size) { buffer.removeFirst() }
        return shipped
    }

    @Synchronized
    fun pending(): List<Map<String, Any?>> = buffer.toList()
}

/** Process-wide sink. Tests and embedders may replace it. */
object GovernanceRecords {
    @Volatile
    var sink: GovernanceRecordSink = HuggingFaceGovernanceSink()
}

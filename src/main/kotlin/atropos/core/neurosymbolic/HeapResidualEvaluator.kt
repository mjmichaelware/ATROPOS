/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.neurosymbolic

/**
 * SD7-T-152: Byte-accurate heap residual evaluator.
 * Reads a heap measurement and checks that unreferenced bytes after collection stay within the
 * limit. All of PRE_GC, POST_GC, UNREFERENCED_RESIDUAL and WARMUP_ITERATIONS must be measured:
 * a missing number is not a zero.
 */
data class HeapResidualReport(
    val preGcBytes: Long,
    val postGcBytes: Long,
    val residualUnreferencedBytes: Long,
    val warmupIterationsCompleted: Int,
    val errorRate: Double,
    val passed: Boolean
)

class HeapResidualEvaluator(
    private val maxPermissibleResidualBytes: Long = 0L,
    private val requiredWarmupIterations: Int = 3,
    private val maxPermissibleErrorRate: Double = 1e-6
) {

    fun evaluate(heapDump: String): Boolean {
        return evaluateResidual(heapDump).passed
    }

    fun evaluateResidual(heapDump: String): HeapResidualReport {
        val lines = heapDump.lines().map { it.trim() }
        fun measured(name: String): Long? = lines.firstOrNull { it.startsWith("$name:") }
            ?.substringAfter(":")?.trim()?.toLongOrNull()?.takeIf { it >= 0L }

        val preGc = measured("PRE_GC")
        val postGc = measured("POST_GC")
        val residual = measured("UNREFERENCED_RESIDUAL")
        val warmups = measured("WARMUP_ITERATIONS")?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt()
        val complete = preGc != null && preGc > 0L && postGc != null && residual != null && warmups != null
        val computedErrorRate = if (complete) residual!!.toDouble() / preGc!!.toDouble() else 1.0

        val passed = complete && warmups!! >= requiredWarmupIterations &&
            residual!! <= maxPermissibleResidualBytes && computedErrorRate < maxPermissibleErrorRate

        return HeapResidualReport(
            preGcBytes = preGc ?: 0L,
            postGcBytes = postGc ?: 0L,
            residualUnreferencedBytes = residual ?: 0L,
            warmupIterationsCompleted = warmups ?: 0,
            errorRate = computedErrorRate,
            passed = passed
        )
    }
}

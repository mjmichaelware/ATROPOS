// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.triage

import atropos.core.governance.records.GovernanceRecords
import atropos.core.verification.charter.ChartedTest
import atropos.core.verification.charter.CharterRegistry

enum class TriageVerdict { KEEP, FIX, RETIRE, DELETE }

/** Static cost signals for one test file; runtime is added once tests may run (SD12-TT-07). */
data class TestCost(
    val lines: Int,
    val flakinessSignals: Int,
    val editsNeeded: Int,
    val runtimeMillis: Long? = null
) {
    /** 0 is free; every 100 lines, flaky construct, needed edit or second of runtime costs 1. */
    val score: Double
        get() = lines / 100.0 + flakinessSignals + editsNeeded + (runtimeMillis ?: 0L) / 1000.0
}

data class TriageInput(
    val file: String,
    val charter: ChartedTest?,
    val cost: TestCost,
    val defectsCaught: Int,
    val guardsLaw: Boolean,
    val replacementFile: String? = null
)

data class TriageDecision(
    val file: String,
    val verdict: TriageVerdict,
    val reason: String,
    val recordId: String,
    val guardsLaw: Boolean
)

/**
 * SD12-TT-03. Sorts existing tests by fixed criteria before anyone touches them:
 * a kept test must carry a usable charter; an expensive test that has never caught a defect is
 * retired; a law-guarding test is never deleted without a replacement. Every verdict is shipped
 * as `TEST_TRIAGE_VERDICT` so a deletion commit can cite its record ID.
 */
object TestTriage {
    const val EXPENSIVE = 5.0

    private val FLAKY = listOf(
        Regex("""Thread\.sleep\("""), Regex("""Instant\.now\(\)|System\.currentTimeMillis\(\)"""),
        Regex("""Random\(\)|Math\.random\(\)"""), Regex("""https?://"""), Regex("""ProcessBuilder\(""")
    )

    fun flakinessSignals(source: String): Int = FLAKY.sumOf { it.findAll(source).count() }

    fun decide(input: TriageInput): TriageDecision {
        val charterDefects = input.charter?.let { CharterRegistry.defects(it) }
        val (verdict, reason) = when {
            input.cost.score >= EXPENSIVE && input.defectsCaught == 0 && !input.guardsLaw ->
                TriageVerdict.RETIRE to "cost ${"%.1f".format(input.cost.score)} with no defect ever caught"
            input.cost.score >= EXPENSIVE && input.defectsCaught == 0 && input.replacementFile != null ->
                TriageVerdict.DELETE to "law-guarding test replaced by ${input.replacementFile}"
            input.charter == null -> TriageVerdict.FIX to "no charter"
            !charterDefects.isNullOrEmpty() -> TriageVerdict.FIX to charterDefects.joinToString("; ")
            input.cost.editsNeeded > 0 -> TriageVerdict.FIX to "${input.cost.editsNeeded} edit(s) needed"
            else -> TriageVerdict.KEEP to "charted, cost ${"%.1f".format(input.cost.score)}"
        }
        val recordId = "triage-" + Integer.toHexString((input.file + verdict + reason).hashCode())
        GovernanceRecords.sink.emit("TEST_TRIAGE_VERDICT", mapOf(
            "record_id" to recordId, "test" to input.file, "verdict" to verdict.name, "reason" to reason,
            "cost" to input.cost.score, "defects_caught" to input.defectsCaught, "guards_law" to input.guardsLaw
        ))
        return TriageDecision(input.file, verdict, reason, recordId, input.guardsLaw)
    }
}

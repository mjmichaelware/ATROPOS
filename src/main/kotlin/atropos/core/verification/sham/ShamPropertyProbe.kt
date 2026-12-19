// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.sham

import atropos.core.verification.ExtremeIntegerDomainGenerator
import atropos.core.verification.FuzzDomainGenerators
import java.util.Random

/** A relationship a charter says must hold between inputs and outputs. */
enum class ChartedRelation {
    /** Different inputs must be able to produce different outputs. */
    DEPENDS_ON_INPUT,
    /** A larger input must never produce a smaller output. */
    NON_DECREASING
}

data class ProbeResult(
    val relation: ChartedRelation,
    val passed: Boolean,
    val trials: Int,
    val distinctOutputs: Int,
    val counterexample: String?
) {
    val sham: Boolean get() = !passed
}

/**
 * SD12-AF-02. Dynamic half of the sham detector: cross-examines a function with inputs it was
 * not written for, drawn from [FuzzDomainGenerators] and the extreme-integer domain, and checks
 * the relationship its charter names. A function that answers every question the same way fails
 * DEPENDS_ON_INPUT whatever its source looks like.
 */
class ShamPropertyProbe(private val seed: Long = 1337L) {

    fun probeText(relation: ChartedRelation = ChartedRelation.DEPENDS_ON_INPUT, fn: (String) -> Any?): ProbeResult {
        val inputs = FuzzDomainGenerators(seed).generateValues()
        val outputs = inputs.map { input -> runCatching { fn(input) }.fold({ it.toString() }, { "throws ${it.javaClass.simpleName}" }) }
        val distinct = outputs.toSet().size
        return ProbeResult(relation, distinct > 1, inputs.size, distinct,
            if (distinct > 1) null else "all ${inputs.size} inputs produced ${outputs.firstOrNull()}")
    }

    fun probeNumber(relation: ChartedRelation, domain: LongRange = -1_000_000L..1_000_000L, fn: (Long) -> Double): ProbeResult {
        val rng = Random(seed)
        val extremes = ExtremeIntegerDomainGenerator(Random(seed)).generate(40).filter { it in domain }
        val inputs = (extremes + domain.first + domain.last + (1..200).map { domain.first + Math.floorMod(rng.nextLong(), domain.last - domain.first + 1) })
            .distinct().sorted()
        val outputs = inputs.map { fn(it) }
        val distinct = outputs.toSet().size
        return when (relation) {
            ChartedRelation.DEPENDS_ON_INPUT -> ProbeResult(relation, distinct > 1, inputs.size, distinct,
                if (distinct > 1) null else "all ${inputs.size} inputs produced ${outputs.first()}")
            ChartedRelation.NON_DECREASING -> {
                val drop = inputs.indices.drop(1).firstOrNull { outputs[it] < outputs[it - 1] }
                val ok = drop == null && distinct > 1
                ProbeResult(relation, ok, inputs.size, distinct, when {
                    drop != null -> "f(${inputs[drop - 1]})=${outputs[drop - 1]} > f(${inputs[drop]})=${outputs[drop]}"
                    distinct <= 1 -> "constant ${outputs.first()} over ${inputs.size} inputs"
                    else -> null
                })
            }
        }
    }
}

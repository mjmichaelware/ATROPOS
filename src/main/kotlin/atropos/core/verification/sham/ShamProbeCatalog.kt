// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.sham

import atropos.core.dopamine.RewardCalculator
import atropos.core.verification.LocDecompositionGate
import atropos.dopamine.signals.BoundedDeterministicRewardCalculator

/** One engine function whose charter names a relationship between its input and output. */
data class ProbeTarget(val id: String, val charter: String, val run: (ShamPropertyProbe) -> ProbeResult)

/**
 * SD12-AF-02 drill. The engine functions the anti-faking layer itself leans on, each probed for
 * the relationship its charter states. If any of them were replaced by a constant or an
 * input-ignoring stub, its probe fails here no matter how its source reads.
 */
object ShamProbeCatalog {
    val DEFAULT: List<ProbeTarget> = listOf(
        ProbeTarget("reward-ratio", "a higher success rate at fixed latency and cost never lowers the reward") { probe ->
            probe.probeNumber(ChartedRelation.NON_DECREASING, 0L..1_000L) { n -> RewardCalculator.computeReward(n / 1_000.0, 1_000.0, 0.05) }
        },
        ProbeTarget("loc-verdict", "a longer new file never receives a milder size verdict") { probe ->
            probe.probeNumber(ChartedRelation.NON_DECREASING, 0L..2_000L) { n -> LocDecompositionGate().judge("Probe.kt", n.toInt(), null).verdict.ordinal.toDouble() }
        },
        ProbeTarget("reward-connectivity", "the bounded reward depends on how many edges the change connects") { probe ->
            probe.probeNumber(ChartedRelation.DEPENDS_ON_INPUT, 0L..500L) { n ->
                BoundedDeterministicRewardCalculator().evaluateReward("probe", true, false, false, n.toInt()).compositeScalarReward
            }
        },
        ProbeTarget("sham-scanner", "the sham scanner's verdict depends on the source it is given") { probe ->
            probe.probeText { text -> ShamPatternScanner.scan("fun f(x: Int): Int = ${if (text.length % 2 == 0) "x + 1" else "0"}").size }
        }
    )

    fun run(targets: List<ProbeTarget> = DEFAULT, seed: Long = 1337L): List<Pair<ProbeTarget, ProbeResult>> {
        val probe = ShamPropertyProbe(seed)
        return targets.map { it to it.run(probe) }
    }
}

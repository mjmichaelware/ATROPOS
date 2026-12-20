/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.dopamine.signals

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * BoundedDeterministicRewardCalculator
 *
 * Implements Phase 20 & 21 Closed-Form Deterministic Multi-Factor Reward Calculus.
 * Strictly bounded via tanh-clamped sensitization to prevent gradient explosions in deep RL:
 * R(e) = B(e) * C(e) * H(e) * M(e) * D(e) + P(e) - L(e)
 */
data class RewardFactorVector(
    val baseOutcome: Double,
    val connectivityDensity: Double,
    val habituationMultiplier: Double,
    val myelinationScale: Double,
    val developmentalGain: Double,
    val painPenalty: Double,
    val lengthPenalty: Double,
    val compositeScalarReward: Double
)

class BoundedDeterministicRewardCalculator(
    private val etaDecay: Double = 0.08,
    private val lengthPenaltyAlpha: Double = 0.0001
) {
    private val actionFrequencies = ConcurrentHashMap<String, AtomicInteger>()
    private val faultRecurrences = ConcurrentHashMap<String, AtomicInteger>()
    private val myelinationCounters = ConcurrentHashMap<String, AtomicInteger>()

    fun evaluateReward(
        actionKey: String,
        isPermanentFix: Boolean,
        isRejectedOrSurvivingMutant: Boolean,
        isFraudOrDomainViolation: Boolean,
        connectedEdgesCount: Int,
        averageDegree: Double = 4.0,
        developmentalPhaseGain: Double = 1.0,
        trajectoryTokenLength: Int = 100
    ): RewardFactorVector {
        val nIdentical = actionFrequencies.computeIfAbsent(actionKey) { AtomicInteger(0) }.incrementAndGet()
        val pathwaySuccess = if (isPermanentFix) {
            myelinationCounters.computeIfAbsent(actionKey) { AtomicInteger(0) }.incrementAndGet()
        } else {
            myelinationCounters.computeIfAbsent(actionKey) { AtomicInteger(0) }.get()
        }
        val recurrences = if (!isPermanentFix && isRejectedOrSurvivingMutant) {
            faultRecurrences.computeIfAbsent(actionKey) { AtomicInteger(0) }.incrementAndGet()
        } else {
            0
        }
        return compose(
            baseOutcome = baseOutcome(isPermanentFix, isRejectedOrSurvivingMutant, isFraudOrDomainViolation),
            connectedEdges = connectedEdgesCount.toDouble(),
            averageDegree = averageDegree,
            priorIdentical = (nIdentical - 1).toDouble(),
            pathwaySuccess = pathwaySuccess.toDouble(),
            developmentalPhaseGain = developmentalPhaseGain,
            recurrences = recurrences.toDouble(),
            trajectoryTokens = trajectoryTokenLength.toDouble()
        )
    }

    /**
     * The reward formula itself, computed from its inputs alone (SD12-AF-04 checks it against worked
     * and hidden examples): R = B·C·H·M·D + P − L, where
     * C = tanh(0.75·E / max(1, deg)), H = exp(−η·n), M = 1 + 0.2·ln(1 + s), D = clamp(g, 0.1, 2),
     * P = −3·tanh(0.3·r) (0 when r = 0), L = min(α·T, 0.5).
     */
    fun compose(
        baseOutcome: Double,
        connectedEdges: Double,
        averageDegree: Double,
        priorIdentical: Double,
        pathwaySuccess: Double,
        developmentalPhaseGain: Double,
        recurrences: Double,
        trajectoryTokens: Double
    ): RewardFactorVector {
        val connectivityDensity = Math.tanh(0.75 * connectedEdges / Math.max(1.0, averageDegree))
        val habituation = Math.exp(-etaDecay * priorIdentical)
        val myelination = 1.0 + 0.2 * Math.log(1.0 + pathwaySuccess)
        val developmentalGain = developmentalPhaseGain.coerceIn(0.1, 2.0)
        val pain = if (recurrences > 0.0) -3.0 * Math.tanh(0.3 * recurrences) else 0.0
        val lengthPenalty = (trajectoryTokens * lengthPenaltyAlpha).coerceAtMost(0.5)
        val composite = (baseOutcome * connectivityDensity * habituation * myelination * developmentalGain) + pain - lengthPenalty

        return RewardFactorVector(
            baseOutcome = baseOutcome,
            connectivityDensity = connectivityDensity,
            habituationMultiplier = habituation,
            myelinationScale = myelination,
            developmentalGain = developmentalGain,
            painPenalty = pain,
            lengthPenalty = lengthPenalty,
            compositeScalarReward = composite
        )
    }

    companion object {
        /** B(e): fraud dominates, then a permanent fix, then a rejected change or surviving mutant. */
        fun baseOutcome(isPermanentFix: Boolean, isRejectedOrSurvivingMutant: Boolean, isFraudOrDomainViolation: Boolean): Double = when {
            isFraudOrDomainViolation -> -10.0
            isPermanentFix -> +1.0
            isRejectedOrSurvivingMutant -> -1.5
            else -> 0.1
        }

        val defaultCalculator = BoundedDeterministicRewardCalculator()
    }
}

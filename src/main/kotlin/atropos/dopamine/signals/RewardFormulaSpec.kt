// SPDX-License-Identifier: AGPL-3.0-only
package atropos.dopamine.signals

import atropos.core.verification.formula.ComputedFormula
import atropos.core.verification.formula.DimensionlessArgument
import atropos.core.verification.formula.FormulaExample
import atropos.core.verification.formula.FormulaSpec
import atropos.core.verification.formula.FormulaTerm
import atropos.core.verification.formula.FormulaVariable

/**
 * SD12-AF-04. The composite reward R = B·C·H·M·D + P − L as a checkable formula. The worked
 * examples were computed outside the engine from the formula as stated, not by running it.
 */
object RewardFormulaSpec {
    const val ID = "dopamine-composite-reward"

    val spec = FormulaSpec(
        id = ID,
        claimId = "SD11-C-001",
        statement = "R = B·C·H·M·D + P − L; C = tanh(0.75·E/max(1,deg)), H = exp(−0.08·n), M = 1 + 0.2·ln(1+s), " +
            "D = clamp(g,0.1,2), P = −3·tanh(0.3·r), L = min(0.0001·T, 0.5)",
        outputUnit = "reward",
        variables = listOf(
            FormulaVariable("B", "reward", -10.0, 1.0),
            FormulaVariable("E", "edges", 0.0, 40.0),
            FormulaVariable("deg", "edges", 1.0, 12.0),
            FormulaVariable("n", "actions", 0.0, 30.0),
            FormulaVariable("s", "fixes", 0.0, 50.0),
            FormulaVariable("g", "1", 0.1, 2.0),
            FormulaVariable("r", "faults", 0.0, 20.0),
            FormulaVariable("T", "tokens", 0.0, 4000.0)
        ),
        terms = listOf(FormulaTerm("B·C·H·M·D", "reward"), FormulaTerm("P", "reward"), FormulaTerm("L", "reward")),
        dimensionlessArguments = listOf(
            DimensionlessArgument("tanh(0.75·E/deg)", "edges", "edges"),
            DimensionlessArgument("exp(−η·n)", "1"),
            DimensionlessArgument("ln(1+s)", "1"),
            DimensionlessArgument("tanh(0.3·r)", "1")
        ),
        worked = listOf(
            example(1.0, 8.0, 4.0, 0.0, 1.0, 1.0, 0.0, 100.0, 1.0206284456454058),
            example(-1.5, 3.0, 2.0, 2.0, 0.0, 1.5, 2.0, 2000.0, -3.362840681840456),
            example(-10.0, 12.0, 3.0, 5.0, 4.0, 3.0, 1.0, 9000.0, -19.008054297186497),
            example(0.1, 0.0, 4.0, 0.0, 0.0, 0.05, 0.0, 0.0, 0.0)
        )
    )

    /** The engine's own computation, reached through the calculator's pure formula. */
    val code = ComputedFormula { x ->
        BoundedDeterministicRewardCalculator().compose(
            baseOutcome = x.getValue("B"), connectedEdges = x.getValue("E"), averageDegree = x.getValue("deg"),
            priorIdentical = x.getValue("n"), pathwaySuccess = x.getValue("s"), developmentalPhaseGain = x.getValue("g"),
            recurrences = x.getValue("r"), trajectoryTokens = x.getValue("T")
        ).compositeScalarReward
    }

    private fun example(B: Double, E: Double, deg: Double, n: Double, s: Double, g: Double, r: Double, T: Double, expected: Double) =
        FormulaExample(mapOf("B" to B, "E" to E, "deg" to deg, "n" to n, "s" to s, "g" to g, "r" to r, "T" to T), expected, 1e-9)
}

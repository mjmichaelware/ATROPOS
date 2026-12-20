// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.formula

/** One input of a formula, with its unit and the range its responsiveness is probed over. */
data class FormulaVariable(val name: String, val unit: String, val low: Double, val high: Double) {
    init { require(low < high) { "variable $name needs a non-empty probe range" } }
}

/** An additive term of the formula. Every term must carry the formula's output unit. */
data class FormulaTerm(val name: String, val unit: String)

/**
 * The argument of a transcendental function (tanh, exp, log) must be dimensionless: its numerator
 * and denominator units must cancel. [numerator] and [denominator] are units; "1" is dimensionless.
 */
data class DimensionlessArgument(val function: String, val numerator: String, val denominator: String = "1")

/** Inputs and the output the formula must give for them, within [tolerance]. */
data class FormulaExample(val inputs: Map<String, Double>, val expected: Double, val tolerance: Double = 1e-9)

/**
 * SD12-AF-04. A formula an atom states, in a form that can be checked: who governs it ([claimId]),
 * its units, and worked examples taken from the spec. Hidden examples are not here; they are held
 * by the Auditor ([HiddenExampleVault]) and revealed only at grading.
 */
data class FormulaSpec(
    val id: String,
    val claimId: String,
    val statement: String,
    val outputUnit: String,
    val variables: List<FormulaVariable>,
    val terms: List<FormulaTerm>,
    val dimensionlessArguments: List<DimensionlessArgument>,
    val worked: List<FormulaExample>
) {
    init {
        require(id.isNotBlank() && statement.isNotBlank()) { "a formula has an id and a statement" }
        require(variables.map { it.name }.toSet().size == variables.size) { "formula $id repeats a variable" }
    }
}

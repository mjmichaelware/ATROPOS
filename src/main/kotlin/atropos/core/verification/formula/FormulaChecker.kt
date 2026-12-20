// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.formula

import kotlin.math.abs

/** The code under test: the formula as the engine computes it. */
fun interface ComputedFormula {
    fun compute(inputs: Map<String, Double>): Double
}

data class FormulaVerdict(val formulaId: String, val failures: List<String>, val hiddenGraded: Int) {
    val passed: Boolean get() = failures.isEmpty()
}

/**
 * SD12-AF-04. A formula counts as computed, not displayed, only when:
 *  1. its units agree: every additive term has the output unit, every transcendental argument
 *     is dimensionless;
 *  2. it reproduces every worked example from the spec;
 *  3. it reproduces every hidden example the Auditor reveals at grading;
 *  4. every input moves the output somewhere in its range. A formula written as text beside a
 *     constant fails here, because nothing the inputs do reaches the result.
 */
object FormulaChecker {
    private const val PROBE_STEPS = 9

    fun check(spec: FormulaSpec, code: ComputedFormula, hidden: List<FormulaExample> = emptyList()): FormulaVerdict {
        val failures = mutableListOf<String>()
        spec.terms.filter { it.unit != spec.outputUnit }
            .forEach { failures += "term ${it.name} is in ${it.unit}, but the formula gives ${spec.outputUnit}" }
        spec.dimensionlessArguments.filter { it.numerator != it.denominator }
            .forEach { failures += "${it.function} takes ${it.numerator}/${it.denominator}, which is not dimensionless" }
        failures += examples("worked", spec, code, spec.worked)
        failures += examples("hidden", spec, code, hidden)
        failures += unresponsive(spec, code)
        return FormulaVerdict(spec.id, failures, hidden.size)
    }

    private fun examples(kind: String, spec: FormulaSpec, code: ComputedFormula, examples: List<FormulaExample>): List<String> =
        examples.mapIndexedNotNull { i, example ->
            val unknown = example.inputs.keys - spec.variables.map { it.name }.toSet()
            if (unknown.isNotEmpty()) return@mapIndexedNotNull "$kind example ${i + 1} names unknown inputs $unknown"
            val actual = runCatching { code.compute(example.inputs) }
            when {
                actual.isFailure -> "$kind example ${i + 1} threw ${actual.exceptionOrNull()?.message}"
                !actual.getOrThrow().isFinite() || abs(actual.getOrThrow() - example.expected) > example.tolerance ->
                    "$kind example ${i + 1}: expected ${example.expected} ± ${example.tolerance}, computed ${actual.getOrThrow()}"
                else -> null
            }
        }

    private fun unresponsive(spec: FormulaSpec, code: ComputedFormula): List<String> {
        val base = spec.worked.firstOrNull()?.inputs ?: spec.variables.associate { it.name to (it.low + it.high) / 2 }
        return spec.variables.mapNotNull { variable ->
            val outputs = (0 until PROBE_STEPS).map { step ->
                val value = variable.low + (variable.high - variable.low) * step / (PROBE_STEPS - 1)
                runCatching { code.compute(base + (variable.name to value)) }.getOrNull()
            }
            val distinct = outputs.filterNotNull().map { it.toBits() }.toSet()
            if (distinct.size <= 1) "input ${variable.name} never changes the result over ${variable.low}..${variable.high}: displayed, not computed" else null
        }
    }
}

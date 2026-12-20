// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.formula

import atropos.dopamine.signals.RewardFormulaSpec

/** A formula and the engine code that claims to compute it. */
data class RegisteredFormula(val spec: FormulaSpec, val code: ComputedFormula)

/**
 * SD12-AF-04. Every formula the engine claims to compute. Each one is a leaf under its claim's
 * LAW node (SD12-TT-05): [grade] runs the worked examples, the Auditor's hidden examples, the
 * unit check and the responsiveness probe.
 */
object FormulaRegistry {
    val formulas: List<RegisteredFormula> = listOf(
        RegisteredFormula(RewardFormulaSpec.spec, RewardFormulaSpec.code)
    )

    fun grade(vault: HiddenExampleVault, grader: String, implementer: String): List<FormulaVerdict> =
        formulas.map { f -> FormulaChecker.check(f.spec, f.code, vault.reveal(f.spec.id, grader, implementer)) }
}

// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.formula

import atropos.core.verification.charter.Charter
import atropos.dopamine.signals.RewardFormulaSpec
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-formula-computed-01",
    guards = ["SD12-AF-04"],
    statement = "If an atom states a formula, then the engine's code must compute it: agree on units, reproduce the spec's worked examples and the Auditor's hidden examples, and let every input move the result.",
    hit = "The composite reward reproduces its worked examples and hidden examples sealed by another role; a constant, a wrong coefficient, a dropped input or mismatched units is refused; hidden examples are revealed only to a different auditor and survive a restart.",
    miss = "A formula written beside a constant, or with a wrong term, passes; hidden examples leak to the implementer or the implementer's own examples count as hidden.",
    reviewBy = "2027-06-20"
)
class FormulaCheckerTest {
    private val reward = RewardFormulaSpec.spec

    @Test
    fun `the engine's reward formula reproduces its worked examples and every input moves it`() {
        val verdict = FormulaChecker.check(reward, RewardFormulaSpec.code)
        assertTrue(verdict.passed, verdict.failures.toString())
    }

    @Test
    fun `a constant written beside the formula is refused`() {
        val failures = FormulaChecker.check(reward, ComputedFormula { 1.0206284456454058 }).failures
        assertTrue(failures.any { "worked example 2" in it }, failures.toString())
        assertEquals(reward.variables.size, failures.count { "displayed, not computed" in it })
    }

    @Test
    fun `a wrong coefficient or a dropped input is refused`() {
        val wrongCoefficient = ComputedFormula { x -> RewardFormulaSpec.code.compute(x) * 1.01 }
        assertFalse(FormulaChecker.check(reward, wrongCoefficient).passed)
        val droppedTokens = ComputedFormula { x -> RewardFormulaSpec.code.compute(x + ("T" to 0.0)) }
        val failures = FormulaChecker.check(reward, droppedTokens).failures
        assertTrue(failures.any { it.startsWith("input T never changes") }, failures.toString())
    }

    @Test
    fun `mismatched units are refused before any example runs`() {
        val bad = reward.copy(terms = reward.terms + FormulaTerm("L", "tokens"),
            dimensionlessArguments = reward.dimensionlessArguments + DimensionlessArgument("tanh(E)", "edges"))
        val failures = FormulaChecker.check(bad, RewardFormulaSpec.code).failures
        assertTrue(failures.any { "term L is in tokens" in it }, failures.toString())
        assertTrue(failures.any { "not dimensionless" in it }, failures.toString())
    }

    @Test
    fun `hidden examples reach only another auditor, survive a restart, and catch what worked examples miss`() {
        val dir = Files.createTempDirectory("hidden-examples-")
        val inputs = mapOf("B" to 1.0, "E" to 20.0, "deg" to 5.0, "n" to 3.0, "s" to 2.0, "g" to 1.2, "r" to 0.0, "T" to 300.0)
        val expected = 1.0 * kotlin.math.tanh(0.75 * 20.0 / 5.0) * kotlin.math.exp(-0.08 * 3.0) * (1.0 + 0.2 * kotlin.math.ln(3.0)) * 1.2 - 0.03
        HiddenExampleVault(dir).seal(reward.id, "auditor-b", FormulaExample(inputs, expected, 1e-9))
        HiddenExampleVault(dir).seal(reward.id, "worker-1", FormulaExample(inputs, 999.0, 1e-9))
        Files.write(dir.resolve("${reward.id}.tsv"), "auditor-b\tB=1".toByteArray(), StandardOpenOption.APPEND)

        val reopened = HiddenExampleVault(dir)
        assertFailsWith<IllegalArgumentException> { reopened.reveal(reward.id, "worker-1", "worker-1") }
        assertFailsWith<IllegalArgumentException> { reopened.reveal(reward.id, "auditor-a", "auditor-a") }
        val hidden = reopened.reveal(reward.id, "auditor-a", "worker-1")
        assertEquals(1, hidden.size)
        assertTrue(FormulaChecker.check(reward, RewardFormulaSpec.code, hidden).passed)

        // Passes every worked example but differs off them: only the hidden example exposes it.
        val overfit = ComputedFormula { x ->
            val base = RewardFormulaSpec.code.compute(x)
            if (reward.worked.any { it.inputs == x }) base else base + 0.25
        }
        val failures = FormulaChecker.check(reward, overfit, hidden).failures
        assertEquals(listOf("hidden example 1"), failures.map { it.substringBefore(":") })
    }
}

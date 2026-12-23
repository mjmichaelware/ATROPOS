// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification

import atropos.core.verification.charter.Charter
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-compile-assurance-01",
    guards = ["SD7-T3-012", "SD7-R-054", "SD12-AF-02"],
    statement = "If a compile gate claims a second opinion, then a second compiler or a property fuzz run must actually have given it.",
    hit = "Agreement passes, divergence and failed fuzzing refuse, and a missing second opinion refuses and says it was not run.",
    miss = "One compile passes as two, or a solver timeout is reported as fuzzed when nothing was fuzzed.",
    reviewBy = "2027-06-23"
)
class CompileAssuranceTest {
    private val root = Files.createTempDirectory("compile-assurance-")

    private fun gate(name: String, exit: Int) = GovernedCompileGate(
        repoRoot = root,
        command = listOf("./gradlew", name),
        processRunner = { _, _ -> GovernedCompileGate.CompileRun(exit, name) }
    )

    @Test
    fun `two compilers must both have run and agreed`() {
        val primary = gate("compileKotlin", 0)
        assertTrue(primary.verifyDualOracleDifferential("n1", gate("compileKotlinNative", 0)).passed)
        val divergence = primary.verifyDualOracleDifferential("n1", gate("compileKotlinNative", 1))
        assertFalse(divergence.passed)
        assertTrue("divergence" in divergence.message, divergence.message)
        assertFalse(primary.verifyDualOracleDifferential("n1", null).passed)
        assertFalse(primary.verifyDualOracleDifferential("n1", gate("compileKotlin", 0)).passed, "the same compiler twice is one opinion")
    }

    @Test
    fun `a solver timeout needs a fuzz run that really happened`() {
        val primary = gate("compileKotlin", 0)
        var runs = 0
        assertTrue(primary.verifyWithAssuranceFallback("n1", solverTimedOut = true) { runs++; true }.passed)
        assertEquals(1, runs)
        assertFalse(primary.verifyWithAssuranceFallback("n1", solverTimedOut = true) { false }.passed)
        assertFalse(primary.verifyWithAssuranceFallback("n1", solverTimedOut = true).passed)
        assertTrue(primary.verifyWithAssuranceFallback("n1", solverTimedOut = false).passed)
    }
}

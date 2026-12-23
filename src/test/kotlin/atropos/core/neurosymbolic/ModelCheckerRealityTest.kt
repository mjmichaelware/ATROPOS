// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.neurosymbolic

import atropos.core.verification.charter.Charter
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-model-checker-01",
    guards = ["SD7-T-141", "SD7-T-140", "SD12-AF-02"],
    statement = "If a state machine is reported as checked, then the TLC model checker must have finished on it without an error.",
    hit = "TLC output with a completion line passes with TLC's own state count; deadlock, a violated property and no TLC at all do not.",
    miss = "A specification passes because it contains the right words, or a state count is invented.",
    reviewBy = "2027-06-23"
)
class ModelCheckerRealityTest {
    private val harness = TlcModelCheckerHarness(TlcExecutionConfig(toolsJar = Path.of("/nonexistent/tla2tools.jar")))
    private val spec = TlaAlloyGenerator().generate("Store", listOf("load", "save"))

    @Test
    fun `without TLC nothing was checked`() {
        val report = harness.checkSpec(spec)
        assertFalse(report.ran)
        assertFalse(report.passed)
        assertEquals(0L, report.distinctStates)
        assertFalse(harness.check("ZeroDeadlockSafety EventualTerminationLiveness"))
    }

    @Test
    fun `TLC's own output decides`() {
        // Lines printed by TLC 1.7.4 for this generated model, and for two broken copies of it.
        val clean = harness.readReport(0, "Model checking completed. No error has been found.\n36 states generated, 19 distinct states found, 0 states left on queue.\n")
        assertTrue(clean.passed, clean.detail)
        assertEquals(19L, clean.distinctStates)
        assertEquals(36L, clean.statesGenerated)

        val deadlock = harness.readReport(11, "Error: Deadlock reached.\n4 states generated, 3 distinct states found, 1 states left on queue.\n")
        assertFalse(deadlock.passed)
        assertEquals("Error: Deadlock reached.", deadlock.detail)
        assertFalse(harness.readReport(13, "Error: Temporal properties were violated.\n36 states generated, 19 distinct states found\n").passed)
        assertFalse(harness.readReport(0, "Starting...\n").passed)
    }

    @Test
    fun `the generated model assigns every variable in every action`() {
        // TLC refused the earlier model: "Successor state is not completely specified by action Action_load".
        val actions = spec.tlaSpec.split("\n\n").filter { it.startsWith("Action_") }
        assertEquals(2, actions.size)
        assertTrue(actions.all { "UNCHANGED <<state, completed>>" in it && "stepCount < StepBound" in it }, spec.tlaSpec)
    }
}

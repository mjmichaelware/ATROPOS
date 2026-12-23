// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.neurosymbolic

import atropos.core.verification.charter.Charter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-heap-measurement-01",
    guards = ["SD7-T-152", "SD12-AF-02"],
    statement = "If the heap is reported as clean, then every number behind that report must have been measured.",
    hit = "A complete clean measurement passes; a leak, too few warm-ups or a missing number does not.",
    miss = "An empty dump passes because missing numbers are filled in with good ones.",
    reviewBy = "2027-06-23"
)
class HeapMeasurementTest {
    private val clean = "PRE_GC: 1000\nPOST_GC: 500\nUNREFERENCED_RESIDUAL: 0\nWARMUP_ITERATIONS: 3"

    @Test
    fun `a complete clean measurement passes and is reported as measured`() {
        val report = HeapResidualEvaluator().evaluateResidual(clean)
        assertTrue(report.passed)
        assertEquals(500L, report.postGcBytes)
        assertEquals(3, report.warmupIterationsCompleted)
    }

    @Test
    fun `a leak or a missing number does not pass`() {
        val evaluator = HeapResidualEvaluator()
        assertFalse(evaluator.evaluate(""))
        assertFalse(evaluator.evaluate(clean.replace("RESIDUAL: 0", "RESIDUAL: 64")))
        assertFalse(evaluator.evaluate(clean.replace("ITERATIONS: 3", "ITERATIONS: 1")))
        clean.lines().forEach { line -> assertFalse(evaluator.evaluate(clean.replace(line, "")), "passed without $line") }
    }
}

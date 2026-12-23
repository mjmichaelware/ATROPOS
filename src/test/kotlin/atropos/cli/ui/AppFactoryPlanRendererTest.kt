package atropos.cli.ui

import atropos.core.verification.charter.Charter
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-factory-status-01",
    guards = ["SD12-AF-02"],
    statement = "If the owner asks how the factory stands, then the answer comes from the runs in their folder.",
    hit = "No runs, an unfinished one, a failed one and a finished one each read differently and say what to do next.",
    miss = "The window shows the same lines whatever happened, or calls a run finished that has steps left.",
    reviewBy = "2027-06-23"
)
class AppFactoryPlanRendererTest {
    @Test
    fun status_does_not_claim_runtime_acceptance_before_verification() {
        val status = AppFactoryPlanRenderer().renderStatus()

        assertTrue("runtime verification pending" in status)
        assertFalse("final acceptance: ready" in status)
    }
}

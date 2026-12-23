package atropos.core.agent

import atropos.core.verification.charter.Charter
import kotlin.test.Test
import kotlin.test.assertEquals

@Charter(
    id = "CH-self-host-marker-01",
    guards = ["SD12-TT-07"],
    statement = "If a self-build ran, then the source names the goal and the phase that ran last.",
    hit = "The marker holds the goal and the phase of the last run.",
    miss = "The marker still names an earlier run, or none.",
    reviewBy = "2027-06-23"
)
class SelfHostCradleRuntimeStateTest {
    @Test
    fun records_latest_self_host_goal_and_phase() {
        assertEquals("shg-7abcea5c-417", SelfHostCradleRuntimeState.LAST_SELF_HOST_GOAL)
        assertEquals("11", SelfHostCradleRuntimeState.LAST_SELF_HOST_PHASE)
    }
}

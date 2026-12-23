package atropos.core.agent

import atropos.core.verification.charter.Charter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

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

    @Test
    fun source_template_is_deterministic_and_escaped() {
        val source = SelfHostCradleRuntimeState.sourceFor("goal\"-1", "phase\n11")
        assertTrue(source.contains("LAST_SELF_HOST_GOAL: String = \"goal\\\"-1\""))
        assertTrue(source.contains("LAST_SELF_HOST_PHASE: String = \"phase\\n11\""))
    }
}

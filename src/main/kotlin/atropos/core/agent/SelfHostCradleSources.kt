/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.agent

/**
 * What the self-build's own steps write: the marker of the last run, and its test. This is kept out
 * of the marker file because the step replaces that file as a whole.
 */
object SelfHostCradleSources {
    const val MARKER_PATH = "src/main/kotlin/atropos/core/agent/SelfHostCradleRuntimeState.kt"
    const val TEST_PATH = "src/test/kotlin/atropos/core/agent/SelfHostCradleRuntimeStateTest.kt"

    fun marker(goal: String, phase: String): String = """
        package atropos.core.agent

        object SelfHostCradleRuntimeState {
            const val LAST_SELF_HOST_GOAL: String = "${literal(goal)}"
            const val LAST_SELF_HOST_PHASE: String = "${literal(phase)}"
        }
    """.trimIndent()

    fun test(goal: String, phase: String): String = """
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
                assertEquals("${literal(goal)}", SelfHostCradleRuntimeState.LAST_SELF_HOST_GOAL)
                assertEquals("${literal(phase)}", SelfHostCradleRuntimeState.LAST_SELF_HOST_PHASE)
            }
        }
    """.trimIndent()

    private fun literal(value: String): String = value
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("$", "\\$")
        .replace("\n", "\\n")
        .replace("\r", "\\r")
}

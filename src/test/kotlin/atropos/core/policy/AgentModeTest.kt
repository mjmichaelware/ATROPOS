/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.policy

import atropos.core.verification.charter.Charter
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-plan-only-01",
    guards = ["SD12-AF-08"],
    statement = "If the owner chose plan-only mode, then the policy engine refuses every change and program, and still allows reading.",
    hit = "In plan-only mode a file change, a build and a commit are refused while git status runs; in supervised mode the same change is allowed.",
    miss = "ATROPOS says it only plans and still changes files.",
    reviewBy = "2027-06-23"
)
class AgentModeTest {
    private val root = Files.createTempDirectory("atropos-agent-mode-")

    private fun decide(mode: String, action: PolicyActionClass, vararg command: String, paths: List<String> = emptyList()) =
        ExecutionPolicyEngine(root, localOnly = true, agentMode = { mode })
            .evaluate(ExecutionPolicyRequest(action, command.toList(), targetPaths = paths))

    @Test
    fun plan_only_refuses_changes_and_programs() {
        val refused = listOf(
            decide(AgentMode.PLAN_ONLY, PolicyActionClass.FILE_MUTATION, paths = listOf("src/A.kt")),
            decide(AgentMode.PLAN_ONLY, PolicyActionClass.PATCH_APPLY, paths = listOf("src/A.kt")),
            decide(AgentMode.PLAN_ONLY, PolicyActionClass.BUILD_TEST, "./gradlew", "test"),
            decide(AgentMode.PLAN_ONLY, PolicyActionClass.SHELL, "touch", "a.txt"),
            decide(AgentMode.PLAN_ONLY, PolicyActionClass.GIT, "git", "add", "a.txt")
        )

        refused.forEach {
            assertEquals(PolicyDecisionType.DENY, it.decision, "${it.actionClass}: ${it.reason}")
            assertTrue(it.reason.contains("plan-only"), it.reason)
        }
    }

    @Test
    fun plan_only_still_reads() {
        assertTrue(decide(AgentMode.PLAN_ONLY, PolicyActionClass.GIT, "git", "status").allowed)
    }

    @Test
    fun the_same_change_is_allowed_outside_plan_only() {
        val change = decide("supervised", PolicyActionClass.FILE_MUTATION, paths = listOf("src/A.kt"))

        assertTrue(change.allowed, change.reason)
        assertFalse(change.reason.contains("plan-only"))
    }
}

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.policy

import atropos.core.config.AtroposUnifiedConfig

/** What the owner's Agent_Mode setting forbids. The policy engine asks here before anything else. */
object AgentMode {
    const val PLAN_ONLY = "plan-only"

    /** Classes that can change files or run programs that do. */
    private val changing = setOf(
        PolicyActionClass.SHELL,
        PolicyActionClass.SMOKE,
        PolicyActionClass.BUILD_TEST,
        PolicyActionClass.FILE_MUTATION,
        PolicyActionClass.PATCH_APPLY,
        PolicyActionClass.DAEMON
    )
    private val gitReads = setOf("status", "diff", "log", "show", "ls-files", "grep", "rev-parse", "blame", "cat-file")

    fun current(): String = AtroposUnifiedConfig.load().get("Agent_Mode")

    /** Why [request] is refused in [mode], or null when the mode has nothing against it. */
    fun refusal(mode: String, request: ExecutionPolicyRequest): String? {
        if (!mode.equals(PLAN_ONLY, ignoreCase = true)) return null
        val changes = request.actionClass in changing ||
            request.actionClass == PolicyActionClass.GIT && request.command.getOrNull(1)?.lowercase() !in gitReads
        return if (changes) "plan-only mode refuses changes; leave it with /config set Agent_Mode supervised" else null
    }
}

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.interrupt

import java.time.Instant

/**
 * Where a running loop asks, before each step, whether it has to end here.
 *
 * Create one when the run begins: a request from before that was meant for something else. Runs
 * inside runs each hold their own, so the outer one ends as well after the inner one did.
 */
class RunBoundary(
    private val runId: String,
    private val began: Instant = Instant.now(),
    private val state: () -> InterruptState = { InterruptRegistry.controller.state() },
    private val take: (String, String) -> InterruptOutcome = { run, point -> InterruptRegistry.take(run, point) }
) {
    /**
     * Why the run ends before [nextStep], or null while nobody asked for it, or while a freeze
     * could not be written down. The first run to end records where; those around it only end.
     */
    fun stop(nextStep: String): String? {
        val now = state()
        val request = now.requested?.takeUnless { it.requestedAt.isBefore(began) } ?: return null
        if (now.taken == null && take(runId, nextStep) !is InterruptOutcome.Taken) return null
        return "stopped by ${request.requestedBy} (${request.level.canonical}) before $nextStep"
    }

    companion object {
        /** True once a hard stop was asked for after [began]: programs started before it have to end. */
        fun hardStopSince(began: Instant): Boolean = InterruptRegistry.controller.state().requested
            ?.let { it.level == InterruptLevel.HARD && !it.requestedAt.isBefore(began) } == true
    }
}

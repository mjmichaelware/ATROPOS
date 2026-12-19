// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.governance

import atropos.core.governance.records.GovernanceRecordSink
import atropos.core.governance.records.GovernanceRecords

/** Why an agent's reputation moved. */
enum class ReputationEvent(val delta: Int) {
    /** SD12-AF-01: a confirmed fakery pattern. Small and fixed: certainty deters more than severity. */
    CONFIRMED_FAKERY(-1),
    OVERSIGHT_PASSED(1),
    OVERSIGHT_FAILED(-1)
}

/**
 * The single owner of agent reputation. The babysitter rotation (SD12-TT-09) and the trust
 * ramp (SD12-HV-06) read it; every change is shipped to the private dataset and only this
 * run's working copy stays in the product.
 */
class AgentReputation(private val sink: GovernanceRecordSink = GovernanceRecords.sink) {
    private val scores = mutableMapOf<String, Int>()

    @Synchronized
    fun record(subject: String, event: ReputationEvent, detail: String = ""): Int {
        val next = ((scores[subject] ?: 0) + event.delta).coerceIn(FLOOR, CEILING)
        scores[subject] = next
        sink.emit("REPUTATION", mapOf("subject" to subject, "event" to event.name, "delta" to event.delta, "score" to next, "detail" to detail))
        return next
    }

    @Synchronized fun score(subject: String): Int = scores[subject] ?: 0

    /** Rebuilds the working copy from records read back from the dataset. */
    @Synchronized fun restore(previous: Map<String, Int>) { scores.putAll(previous) }

    companion object {
        const val FLOOR = -50
        const val CEILING = 50
        val shared = AgentReputation()
    }
}

// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.oversight

import atropos.core.governance.AgentReputation
import atropos.core.governance.ReputationEvent
import atropos.core.governance.records.GovernanceRecordSink
import atropos.core.governance.records.GovernanceRecords

/**
 * SD12-TT-09. Short-term record of rotations, checked pairs and reputation. Every change is
 * shipped to the private dataset through [sink]; the product keeps only this run's working
 * copy, which [restore] can rebuild from records read back at runtime.
 */
class OversightLedger(
    private val sink: GovernanceRecordSink = GovernanceRecords.sink,
    private val reputation: AgentReputation = AgentReputation(sink)
) {
    private val rotations = mutableListOf<Rotation>()
    private val checked = mutableSetOf<Set<String>>()

    @Synchronized
    fun recordRotation(rotation: Rotation) {
        rotations += rotation
        rotation.pairs.forEach { (a, b) -> checked += setOf(a, b) }
        sink.emit("BABYSITTER_ROTATION", mapOf("commit" to rotation.commitSha,
            "pairs" to rotation.pairs.map { "${it.first}<-${it.second}" }))
    }

    /** Overseen node and its author gain on a pass and lose on a charter-backed failure. */
    @Synchronized
    fun recordOutcome(outcome: PanelOutcome, author: String?) {
        val event = if (outcome.passed) ReputationEvent.OVERSIGHT_PASSED else ReputationEvent.OVERSIGHT_FAILED
        listOfNotNull(outcome.node, author).forEach { reputation.record(it, event, "oversight of ${outcome.node}") }
        sink.emit("OVERSIGHT_OUTCOME", mapOf("node" to outcome.node, "author" to author, "passed" to outcome.passed,
            "third_drawn" to outcome.thirdDrawn, "uncharted" to outcome.uncharted.size))
    }

    @Synchronized fun recent(): List<Rotation> = rotations.toList()
    fun reputationOf(subject: String): Int = reputation.score(subject)

    /** Share of the given shared-resource pairs that have been cross-checked at least once. */
    @Synchronized
    fun coverage(sharedPairs: Collection<Set<String>>): Double =
        if (sharedPairs.isEmpty()) 1.0 else sharedPairs.count { it in checked }.toDouble() / sharedPairs.size

    @Synchronized
    fun restore(previous: List<Rotation>) { previous.forEach { r -> rotations += r; r.pairs.forEach { checked += setOf(it.first, it.second) } } }
}

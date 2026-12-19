// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.tree

/** The kinds of handoff failure an assembled drill must be able to provoke. */
enum class FaultKind { FAKE_SUCCESS, WRONG_ORDER, DELAY, SHARED_RESOURCE_CONTENTION, WRONG_VALUE }

/** A deliberate fault the drill injects and its parent node is required to detect. */
data class FaultSpec(val kind: FaultKind, val description: String)

/** One recorded real input to an assembled drill, with where it was recorded. */
data class DrillInput(val name: String, val values: Map<String, String>, val recordedFrom: String)

/** What one drill run observed: whether the assembly accepted the inputs and what it flagged. */
data class DrillResult(val accepted: Boolean, val flagged: List<String>, val observations: List<String> = emptyList())

/**
 * SD12-TT-06. An assembled scenario for a parent node: its children's code wired together and
 * run on recorded real inputs, once clean and once with [injectFault] applied. The parent is
 * ready only when the clean run is accepted and the faulted run is rejected.
 */
interface ScenarioDrill {
    val nodeId: String
    fun inputs(): List<DrillInput>
    fun injectFault(): FaultSpec
    fun run(inputs: List<DrillInput>, fault: FaultSpec?): DrillResult
}

/** Which drill belongs to which parent. */
class DrillCatalog(private val drills: List<ScenarioDrill>) {
    fun forNode(nodeId: String): ScenarioDrill? = drills.firstOrNull { it.nodeId == nodeId }
    fun nodesWithDrills(): Set<String> = drills.map { it.nodeId }.toSet()

    companion object {
        val DEFAULT = DrillCatalog(listOf(VerificationPillarDrill()))
    }
}

data class DrillOutcome(val cleanAccepted: Boolean, val faultDetected: Boolean, val summary: String) {
    val ready: Boolean get() = cleanAccepted && faultDetected
}

object DrillRunner {
    fun run(drill: ScenarioDrill): DrillOutcome {
        val inputs = drill.inputs()
        if (inputs.isEmpty()) return DrillOutcome(false, false, "${drill.nodeId}: drill has no recorded inputs")
        val clean = drill.run(inputs, null)
        val fault = drill.injectFault()
        val faulted = drill.run(inputs, fault)
        val detected = !faulted.accepted && faulted.flagged.isNotEmpty()
        return DrillOutcome(clean.accepted, detected,
            "${drill.nodeId}: clean=${if (clean.accepted) "accepted" else "rejected " + clean.flagged}, " +
                "fault ${fault.kind}=${if (detected) "detected " + faulted.flagged.first() else "MISSED"}")
    }
}

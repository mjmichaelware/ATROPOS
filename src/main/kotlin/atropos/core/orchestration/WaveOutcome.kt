/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.orchestration

import atropos.core.dag.DagDefinition
import atropos.core.dag.DagNode
import atropos.core.dag.DagNodeState
import atropos.core.factory.AppFileHelper
import atropos.core.factory.FactoryLoopResult
import atropos.core.factory.GeneratedTree
import atropos.core.security.RedactionFilter

/** Reads what a wave left behind from its steps and its folder. A wave with a step still open has not succeeded. */
object WaveOutcome {
    private val DONE = setOf(DagNodeState.COMPLETE, DagNodeState.NOT_APPLICABLE)
    private const val MAX_REASON = 600

    fun of(dag: DagDefinition, loop: FactoryLoopResult, request: WaveExecutionRequest): WaveExecutionResult {
        fun ids(state: DagNodeState) = dag.nodes.filter { it.state == state }.map { it.id }.sorted()
        val completed = ids(DagNodeState.COMPLETE)
        val unfinished = dag.nodes.filter { it.state !in DONE }
        val success = unfinished.isEmpty() && completed.isNotEmpty()
        val hashes = GeneratedTree.hashes(request.targetDirectory)
        return WaveExecutionResult(
            requestId = request.requestId,
            success = success,
            completedAtoms = completed,
            failedAtoms = ids(DagNodeState.FAILED),
            blockedAtoms = ids(DagNodeState.BLOCKED),
            message = if (success) "wave execution completed: ${completed.size} atoms verified" else stopped(unfinished, loop),
            treeSha256 = hashes.takeIf { it.isNotEmpty() }?.let(AppFileHelper::treeDigest),
            dagId = dag.id
        )
    }

    private fun stopped(unfinished: List<DagNode>, loop: FactoryLoopResult): String {
        val redaction = RedactionFilter()
        val steps = unfinished.joinToString("; ") { node ->
            // The end of a tool's output names the error; its beginning is mostly the way there.
            val reason = redaction.redact(listOfNotNull(node.failureReason, node.result).distinct().joinToString(": ").trim()).takeLast(MAX_REASON)
            "${node.id} is ${node.state.name.lowercase()}" + if (reason.isBlank()) "" else " ($reason)"
        }
        return "stopped after ${loop.wavesExecuted} waves, ${loop.terminationReason}: $steps"
    }
}

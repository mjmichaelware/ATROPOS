/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.dag

import atropos.core.AtroposRepoRootLocator
import atropos.core.planning.EvidenceReceipt
import atropos.core.planning.ExecutionEvidence
import atropos.core.planning.NodeClaim
import atropos.core.planning.NodeResult
import atropos.core.planning.PlanningGraphPlugin
import atropos.core.planning.ReadyNode
import atropos.core.planning.Territory
import atropos.core.policy.BoundedAgencyGate
import atropos.core.worktree.IsolatedWorktreeService
import atropos.core.worktree.WorktreeCarryOver
import atropos.core.worktree.WorktreeRecord
import java.nio.file.Files
import java.nio.file.Path

/**
 * Really runs a step's command, in an isolated copy of the project as it is now.
 *
 * Writing the command to a file is not running it: a step passes here only when its process ended
 * with exit code 0 and every file it promised is there. The copy is thrown away afterwards. Only a
 * plain command may hand files back, and only files the step declared.
 */
class DagWorktreeCommandRunner(
    private val repoRoot: Path,
    private val store: DagStore,
    private val worktrees: IsolatedWorktreeService,
    private val agencyGate: BoundedAgencyGate,
    private val carryOver: WorktreeCarryOver = WorktreeCarryOver(repoRoot),
    private val onWorktree: (String, WorktreeRecord?) -> Unit = { _, _ -> }
) {
    fun run(node: DagNode): DagNodeExecutionResult {
        val created = worktrees.createWorktree(node.id, node.territory)
        val record = created.record ?: return failed(node, "no isolated copy to run in: ${created.message}")
        onWorktree(node.id, record)
        return try {
            carryOver.bringIn(record)?.let { return failed(node, it) }
            val ran = runIn(node, record.worktreePath)
            if (ran.ok && node.action == DagNodeAction.RUN_COMMAND) handBack(node, record, ran) else ran
        } finally {
            onWorktree(node.id, null)
            worktrees.removeWorktree(record.id)
        }
    }

    /** Runs the command of [node] in [directory], which the caller has already isolated. */
    fun runIn(node: DagNode, directory: Path): DagNodeExecutionResult {
        val shell = DagNodeShellExecutor(
            repoRoot = repoRoot,
            store = store,
            finisher = DagNodeFinisher(NothingStored),
            territoryViolation = { step, paths -> DagStepTerritory(repoRoot).violation(step, paths) },
            extractCandidatePaths = DagStepTerritory(repoRoot)::pathsIn,
            agencyGate = agencyGate,
            executionDir = directory
        )
        val ran = when (node.action) {
            DagNodeAction.RUN_COMMAND -> shell.runCommand(node, node)
            DagNodeAction.RUN_TEST -> shell.buildTest(node, node)
            DagNodeAction.VERIFY -> shell.verify(node, node)
            else -> shell.gate(node, node)
        }
        if (!ran.ok) return ran
        val missing = declared(node).filterNot { Files.exists(directory.resolve(it).normalize()) }
        return if (missing.isEmpty()) ran else failed(node, "the command ended well but did not leave: ${missing.joinToString(", ")}")
    }

    private fun handBack(node: DagNode, record: WorktreeRecord, ran: DagNodeExecutionResult): DagNodeExecutionResult {
        val changed = carryOver.changedIn(record) ?: return failed(node, "the command's changes could not be listed")
        val (promised, extra) = changed.partition { it in declared(node) }
        if (promised.isNotEmpty() && repoRoot.toAbsolutePath().normalize() == AtroposRepoRootLocator.resolve().toAbsolutePath().normalize()) {
            return failed(node, "Mutation denied: a command step may not change ATROPOS's own source: ${promised.first()}")
        }
        for (path in promised) carryOver.bringBack(record, path)?.let { return failed(node, "output refused: $it") }
        if (extra.isEmpty()) return ran
        val note = "${extra.size} undeclared change(s) were discarded: ${extra.take(5).joinToString(", ")}"
        return ran.copy(message = "${ran.message}\n$note".trim(), result = "${ran.result.orEmpty()}\n$note".trim())
    }

    private fun declared(node: DagNode): List<String> =
        node.expectedOutputs.map { it.substringBefore('#').substringBefore(':').trim() }.filter { it.isNotBlank() }

    private fun failed(node: DagNode, reason: String) =
        DagNodeExecutionResult(node.id, DagNodeState.FAILED, false, reason, reason)

    /** The caller stores the outcome once, after the files are checked, so nothing is stored here. */
    private object NothingStored : PlanningGraphPlugin {
        override fun getReadyNodes(projectId: String, graphVersion: String): List<ReadyNode> = emptyList()
        override fun claimNode(nodeId: String, executorId: String, territory: Territory) =
            NodeClaim(false, nodeId, executorId, territory, reason = "this runner does not claim steps")
        override fun submitEvidence(nodeId: String, evidence: ExecutionEvidence) = EvidenceReceipt(nodeId, false)
        override fun completeNode(nodeId: String, result: NodeResult) = Unit
    }

    companion object {
        /** Steps whose meaning is a command's exit code. */
        val COMMANDS = setOf(
            DagNodeAction.RUN_COMMAND, DagNodeAction.RUN_TEST, DagNodeAction.RUN_BUILD, DagNodeAction.VERIFY,
            DagNodeAction.COMPILE_GATE, DagNodeAction.SMOKE_GATE, DagNodeAction.ACCEPTANCE_GATE
        )
    }
}

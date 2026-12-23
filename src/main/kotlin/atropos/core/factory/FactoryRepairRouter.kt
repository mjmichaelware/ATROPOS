/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.factory

import atropos.core.ProviderFactory
import atropos.core.dag.DagNode
import atropos.core.dag.DagNodeAction
import atropos.core.dag.DagNodeState
import atropos.core.dag.DagStore
import atropos.core.memory.LocalMemoryStore
import atropos.core.orchestration.ProviderWaveModel
import atropos.core.orchestration.RepairDialogue
import atropos.core.orchestration.WaveExecutionRequest
import atropos.core.orchestration.WaveModel
import atropos.core.provider.ProviderCascadeRouter
import atropos.core.dopamine.ProviderDopamineRewardTracker
import atropos.core.thinking.Thinking
import java.nio.file.Path
import java.time.Instant

/**
 * An explicit, atomic repair node spawned in the DAG when verification fails.
 */
data class RepairAtom(
    val id: String,
    val targetNodeId: String,
    val failureReason: String,
    val errorLog: String,
    val attempt: Int,
    val createdAt: Instant = Instant.now()
) {
    fun toDagNode(dagId: String, metaDir: Path): DagNode = DagNode(
        id = id,
        dagId = dagId,
        label = "Repair verification failure for $targetNodeId (attempt $attempt)",
        action = DagNodeAction.PROVIDER_CALL,
        actionPayload = errorLog.take(2000),
        dependencies = listOf(targetNodeId),
        territory = emptyList(),
        expectedOutputs = emptyList(),
        state = DagNodeState.RUNNING,
        createdAt = createdAt,
        updatedAt = createdAt,
        metaFile = metaDir.resolve("$id.meta")
    )

    companion object {
        fun spawn(failedNode: DagNode, errorLog: String, attempt: Int): RepairAtom {
            val safeTargetId = failedNode.id.removePrefix("node-")
            val id = "repair-$safeTargetId-$attempt"
            return RepairAtom(
                id = id,
                targetNodeId = failedNode.id,
                failureReason = failedNode.failureReason ?: "verification failed",
                errorLog = errorLog.ifBlank { failedNode.result ?: "verification failed" },
                attempt = attempt
            )
        }
    }
}

data class RepairAtomResult(
    val success: Boolean,
    val repairAtom: RepairAtom,
    val message: String,
    val patchedFiles: List<String> = emptyList(),
    /** What is due once the repaired step has passed its check. Until then nobody knows whether it was a repair. */
    val whenPassed: () -> Unit = {}
)

/**
 * Routes verification errors and stack traces through deterministic heuristic repair
 * or the active LLM provider cascade to spawn RepairAtoms and patch the project filesystem.
 */
class FactoryRepairRouter(
    private val repoRoot: Path,
    private val dagStore: DagStore,
    private val memoryStore: LocalMemoryStore? = null,
    cascadeRouter: ProviderCascadeRouter = ProviderCascadeRouter(
        factory = ProviderFactory()
    ),
    private val dopamineTracker: ProviderDopamineRewardTracker = ProviderDopamineRewardTracker.SHARED,
    model: WaveModel = ProviderWaveModel(cascadeRouter)
) {
    private val heuristics = DeterministicHeuristicRepairEngine.forProject(repoRoot, dagStore)
    private val dialogue = RepairDialogue(model)

    fun repair(
        dagId: String,
        failedNode: DagNode,
        errorLog: String,
        attempt: Int,
        targetDir: Path = repoRoot,
        /** What the project is measured against. Without it no test can be ruled wrong. */
        request: WaveExecutionRequest? = null
    ): RepairAtomResult {
        val repairAtom = RepairAtom.spawn(failedNode, errorLog, attempt)
        val dagDir = repoRoot.resolve(".atropos/dag/execution/definitions").resolve(dagId)
        val repairNode = repairAtom.toDagNode(dagId, dagDir)

        Thinking.outline("repair", "Spawning RepairAtom [${repairAtom.id}] for failed node ${failedNode.id}")
        Thinking.step("repair", "Writing repair atom to DAG obligation store (attempt $attempt)")
        runCatching { dagStore.writeNode(repairNode) }

        // A file that was not written has nothing in it to repair. Its author is asked again.
        if (failedNode.action == DagNodeAction.CREATE_FILE) {
            val again = "${failedNode.id} is run again: $errorLog"
            runCatching { dagStore.writeNode(repairNode.copy(state = DagNodeState.COMPLETE, result = again, finishedAt = Instant.now())) }
            return RepairAtomResult(success = true, repairAtom = repairAtom, message = again)
        }

        // Step 3: Zero-LLM Deterministic Heuristic Repair Gate
        val heuristic = heuristics.attemptDeterministicRepair(targetDir, failedNode, errorLog)
        if (heuristic.repaired) {
            Thinking.step("repair", "Deterministic heuristic repair succeeded locally via ${heuristic.ruleApplied}; 0 LLM tokens spent")
            dagStore.writeNode(repairNode.copy(
                state = DagNodeState.COMPLETE,
                result = "Heuristically repaired without external LLM via ${heuristic.ruleApplied}: ${heuristic.patchedFiles.joinToString()}",
                finishedAt = Instant.now()
            ))
            return RepairAtomResult(
                success = true,
                repairAtom = repairAtom,
                message = "Heuristically repaired without LLM: ${heuristic.ruleApplied}",
                patchedFiles = heuristic.patchedFiles
            )
        }

        Thinking.step("repair", "asking a model to repair ${failedNode.id}")
        val outcome = dialogue.repair(targetDir, failedNode, errorLog, request)
        val success = outcome.problem == null
        val patched = outcome.files
        if (!success) outcome.author?.let { author ->
            dopamineTracker.recordFailure(
                provider = author,
                action = "factory.repair",
                errorType = "AST_SYNTAX_OR_PATCH_FAILURE",
                exactMistake = outcome.problem.orEmpty()
            )
        }

        val finalNode = repairNode.copy(
            state = if (success) DagNodeState.COMPLETE else DagNodeState.FAILED,
            result = if (success) "repaired by ${outcome.author}: ${patched.joinToString(", ")}" else "not repaired: ${outcome.problem}",
            failureReason = outcome.problem,
            finishedAt = Instant.now()
        )
        runCatching { dagStore.writeNode(finalNode) }

        if (success) {
            Thinking.step("repair", "RepairAtom [${repairAtom.id}] successfully applied ${patched.size} patch(es)")
            memoryStore?.rememberDetailed(
                kind = atropos.core.memory.MemoryKind.NOTE,
                title = "repair applied for ${failedNode.id}",
                body = "files=${patched.joinToString(", ")} provider=${outcome.author}",
                tags = listOf("repair", "success", failedNode.id),
                subjectType = "repair_atom",
                subjectId = repairAtom.id
            )
        } else {
            Thinking.step("repair", "RepairAtom [${repairAtom.id}] failed: ${outcome.problem}")
        }

        return RepairAtomResult(
            success = success,
            repairAtom = repairAtom,
            message = finalNode.result ?: "repair completed",
            patchedFiles = patched,
            whenPassed = {
                outcome.author?.takeIf { success }?.let { author ->
                    dopamineTracker.recordSuccess(
                        provider = author,
                        action = "factory.repair",
                        details = "${failedNode.id} passed after a repair of ${patched.joinToString(", ")}"
                    )
                }
            }
        )
    }
}

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.orchestration

import atropos.core.dag.DagNode
import atropos.core.dag.DagNodeAction
import atropos.core.dag.DagNodeExecutionResult
import atropos.core.dag.DagNodeShellExecutor
import atropos.core.dag.DagNodeFinisher
import atropos.core.dag.DagNodeState
import atropos.core.dag.DagStore
import atropos.core.dag.DagWorktreeCommandRunner
import atropos.core.factory.AppProjectGenerator
import atropos.core.factory.FactoryAcceptanceFreeze
import atropos.core.factory.GeneratedTree
import atropos.core.factory.ProjectLanguage
import atropos.core.memory.LocalMemoryStore
import atropos.core.planning.EvidenceReceipt
import atropos.core.planning.ExecutionEvidence
import atropos.core.planning.NodeClaim
import atropos.core.planning.NodeResult
import atropos.core.planning.PlanningGraphPlugin
import atropos.core.planning.ReadyNode
import atropos.core.planning.StepEvidenceLog
import atropos.core.planning.Territory
import atropos.core.policy.BoundedAgencyGate
import atropos.core.policy.ExecutionPolicyEngine
import atropos.core.supremacy.CapabilityAttenuationSandbox
import atropos.core.thinking.Thinking
import atropos.core.verification.VerifiedCompletionGate
import atropos.core.worktree.IsolatedWorktreeService
import atropos.core.worktree.WorktreeRecord
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * Coordinates wave batch execution, territory disjointness, cryptographic sandboxing
 * via [CapabilityAttenuationSandbox], and worktree lifecycle management.
 */
class WaveBatchExecutionCoordinator(
    private val repoRoot: Path,
    private val dagStore: DagStore,
    private val worktreeService: IsolatedWorktreeService,
    private val completionGate: VerifiedCompletionGate,
    private val memoryStore: LocalMemoryStore,
    private val contractSynthesizer: WaveNodeSynthesizer
) {
    private val activeWorktrees = ConcurrentHashMap<String, WorktreeRecord>()
    private val commands = DagWorktreeCommandRunner(repoRoot, dagStore, worktreeService, BoundedAgencyGate(ExecutionPolicyEngine(repoRoot)))
    private val attenuationSandbox = CapabilityAttenuationSandbox("atropos-crypto-worktree-sandbox".toByteArray(StandardCharsets.UTF_8))

    fun executeWaveBatch(
        readyNodes: List<DagNode>,
        request: WaveExecutionRequest,
        freeze: FactoryAcceptanceFreeze
    ): Set<String> {
        val projectName = AppProjectGenerator.safeName(request.projectSpec.intent.name).ifBlank { request.requestId }
        val isAppFactory = request.targetDirectory.startsWith(repoRoot.resolve("apps")) ||
            request.targetDirectory.startsWith(repoRoot.resolve(".atropos/staging")) ||
            request.targetDirectory.startsWith(repoRoot.resolve(".atropos/generated-projects")) ||
            request.projectSpec.intent.name.isNotBlank()

        // One folder for writing, checking, repairing and delivering. With two of them a repair
        // lands in the copy that nobody checks.
        val sandboxBase = request.targetDirectory
        if (isAppFactory) contractSynthesizer.layFoundation(sandboxBase, request, replaceCheck = true)

        val rootCapabilityToken = attenuationSandbox.createRootToken(
            operations = setOf("read", "write", "compile", "verify", "test"),
            paths = listOf(sandboxBase.toAbsolutePath().normalize().toString()),
            ttlSeconds = 3600
        )

        val completedNodeIds = mutableSetOf<String>()
        // Execute each atom atomically and sequentially: zero parallel race conditions
        for (node in readyNodes) {
            val record = if (isAppFactory) {
                val stagingDir = sandboxBase.resolve(".atropos/staging/${node.id}")
                val detectedLang = ProjectLanguage.layoutFor(ProjectLanguage.detect(request.projectSpec.prompt))
                attenuationSandbox.provisionIsolatedWorktree(stagingDir, detectedLang)

                val nodeToken = attenuationSandbox.attenuateToken(
                    parent = rootCapabilityToken,
                    operationsSubset = setOf("read", "write", "compile", "verify"),
                    pathSubsets = listOf(stagingDir.toAbsolutePath().normalize().toString()),
                    reducedTtlSeconds = 600
                )
                check(attenuationSandbox.validateAction(nodeToken, "write", stagingDir.toAbsolutePath().normalize().toString())) {
                    "CapabilityAttenuationSandbox denied write access: territory escape attempt"
                }

                copyProject(sandboxBase, stagingDir)
                WorktreeRecord(
                    id = "factory-stage-$projectName-${node.id}",
                    jobId = node.id,
                    worktreePath = stagingDir,
                    baselineCommit = "SANDBOX",
                    territory = node.territory,
                    dirtyEvidence = null,
                    createdAt = Instant.now(),
                    updatedAt = Instant.now(),
                    metaFile = stagingDir.resolve("stage.meta")
                )
            } else {
                val result = worktreeService.createWorktree(jobId = node.id, territory = node.territory)
                if (result.ok && result.record != null) {
                    result.record!!
                } else {
                    val stagingDir = request.targetDirectory.resolve(".atropos/staging/${node.id}")
                    Files.createDirectories(stagingDir)
                    WorktreeRecord(
                        id = "local-stage-${node.id}",
                        jobId = node.id,
                        worktreePath = stagingDir,
                        baselineCommit = "HEAD",
                        territory = node.territory,
                        dirtyEvidence = null,
                        createdAt = Instant.now(),
                        updatedAt = Instant.now(),
                        metaFile = stagingDir.resolve("stage.meta")
                    )
                }
            }

            activeWorktrees[node.id] = record
            val nodeResult = executeNodeInWorktree(node, record, request)

            if (nodeResult.ok) {
                completedNodeIds.add(node.id)
                if (record.id.startsWith("factory-stage-") || record.id.startsWith("local-stage-")) {
                    copyProject(record.worktreePath, sandboxBase)
                } else if (node.action !in DagWorktreeCommandRunner.COMMANDS) {
                    // A command leaves no source to merge. A new file is only part of the diff once git is told of it.
                    node.expectedOutputs.forEach { worktreeService.intentToAdd(record.id, it) }
                    val mergeResult = worktreeService.verifyAndMerge(record.id)
                    if (!mergeResult.ok) {
                        memoryStore.rememberFailure(
                            subjectType = "merge_failure",
                            subjectId = request.requestId,
                            title = "worktree merge failed for node ${node.id}",
                            body = mergeResult.message,
                            tags = listOf("wave", "merge", "failed")
                        )
                        worktreeService.rollback(record.id)
                        completedNodeIds.remove(node.id)
                    }
                }
            } else {
                dagStore.writeNode(node.copy(
                    state = DagNodeState.FAILED,
                    result = nodeResult.result ?: nodeResult.message,
                    failureReason = nodeResult.message,
                    finishedAt = Instant.now()
                ))
            }

            activeWorktrees.remove(record.jobId)
            if (!record.id.startsWith("factory-stage-") && !record.id.startsWith("local-stage-") && !(record.verified && record.mergedBack)) {
                worktreeService.removeWorktree(record.id)
            }
        }

        return completedNodeIds
    }

    private fun executeNodeInWorktree(
        node: DagNode,
        worktree: WorktreeRecord,
        request: WaveExecutionRequest
    ): DagNodeExecutionResult {
        if (node.state != DagNodeState.READY && node.state != DagNodeState.PENDING) {
            return DagNodeExecutionResult(node.id, node.state, false, "node already in state ${node.state}")
        }

        try {
            val synthesisResult = contractSynthesizer.synthesizeNode(node, worktree.worktreePath, request)
            if (!synthesisResult.success) {
                if (!worktree.id.startsWith("factory-stage-") && !worktree.id.startsWith("local-stage-")) {
                    worktreeService.rollback(worktree.id)
                }
                return DagNodeExecutionResult(node.id, DagNodeState.FAILED, false, synthesisResult.message)
            }

            if (worktree.id.startsWith("factory-stage-")) {
                Thinking.outline("sandbox", "Sandboxing node ${node.id} execution via CapabilityAttenuationSandbox")
                Thinking.step("sandbox", "Enforcing isolated worktree at ${worktree.worktreePath.fileName}")
                Thinking.detail("sandbox", "Host containment intact: worktree=${worktree.worktreePath}")
                if (node.action in DagWorktreeCommandRunner.COMMANDS) {
                    val lang = ProjectLanguage.layoutFor(
                        ProjectLanguage.detect(request.projectSpec.prompt)
                    )
                    attenuationSandbox.provisionIsolatedWorktree(worktree.worktreePath, lang)
                    Thinking.step("exec", "Running sandboxed verification [${lang.name}]")
                    val shellExec = DagNodeShellExecutor(
                        repoRoot = repoRoot,
                        store = dagStore,
                        finisher = DagNodeFinisher(object : PlanningGraphPlugin {
                            override fun getReadyNodes(projectId: String, graphVersion: String) = emptyList<ReadyNode>()
                            override fun claimNode(nodeId: String, executorId: String, territory: Territory) =
                                NodeClaim(true, nodeId, executorId, territory)
                            override fun submitEvidence(nodeId: String, evidence: ExecutionEvidence) =
                                EvidenceReceipt(nodeId, true)
                            override fun completeNode(nodeId: String, result: NodeResult) = Unit
                        }),
                        territoryViolation = { _, _ -> null },
                        extractCandidatePaths = { emptyList() },
                        executionDir = worktree.worktreePath,
                        projectLanguage = lang
                    )
                    val execResult = when (node.action) {
                        DagNodeAction.RUN_COMMAND -> shellExec.runCommand(node, node)
                        DagNodeAction.RUN_TEST, DagNodeAction.VERIFY -> shellExec.verify(node, node)
                        else -> shellExec.gate(node, node)
                    }
                    Thinking.detail("exec", "Sandboxed verify result: ok=${execResult.ok}, msg=${execResult.message.take(120)}")
                    if (!execResult.ok) {
                        return DagNodeExecutionResult(
                            nodeId = node.id,
                            state = DagNodeState.FAILED,
                            ok = false,
                            message = "sandboxed verification failed: ${execResult.message}",
                            result = execResult.result ?: execResult.message
                        )
                    }
                }

                return DagNodeExecutionResult(
                    nodeId = node.id,
                    state = DagNodeState.COMPLETE,
                    ok = true,
                    message = "node completed in sandbox: ${synthesisResult.message}",
                    result = synthesisResult.message
                )
            }

            val ran = if (node.action in DagWorktreeCommandRunner.COMMANDS) commands.runIn(node, worktree.worktreePath) else null
            if (ran != null && !ran.ok) {
                worktreeService.rollback(worktree.id)
                return ran
            }
            val outcome = ran?.result ?: synthesisResult.message
            StepEvidenceLog(worktree.worktreePath).append(
                node.id, ExecutionEvidence(node.id, StepEvidenceLog.COMPLETION, outcome.take(400), node.expectedOutputs)
            )
            // The gate judges the step as it is after the work, where the work is.
            val gateReport = completionGate.forWorktree(worktree.worktreePath)
                .evaluateNode(node.copy(result = outcome, finishedAt = Instant.now()))
            if (!gateReport.canComplete) {
                worktreeService.rollback(worktree.id)
                return DagNodeExecutionResult(
                    nodeId = node.id,
                    state = DagNodeState.FAILED,
                    ok = false,
                    message = "completion gate failed: ${gateReport.message}"
                )
            }

            return DagNodeExecutionResult(
                nodeId = node.id,
                state = DagNodeState.COMPLETE,
                ok = true,
                message = "node completed successfully",
                result = outcome
            )
        } catch (e: Exception) {
            if (!worktree.id.startsWith("factory-stage-") && !worktree.id.startsWith("local-stage-")) {
                worktreeService.rollback(worktree.id)
            }
            return DagNodeExecutionResult(
                nodeId = node.id,
                state = DagNodeState.FAILED,
                ok = false,
                message = "execution failed: ${e.message}"
            )
        }
    }

    /** The project's own files. Git's records and tool output stay where they are. */
    private fun copyProject(from: Path, to: Path) {
        GeneratedTree.all(from).filterNot { it.endsWith(".meta") }.forEach { path ->
            val target = to.resolve(path)
            target.parent?.let { Files.createDirectories(it) }
            Files.copy(from.resolve(path), target, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun enforceTerritoryDisjointness(nodes: List<DagNode>): Boolean {
        if (nodes.size <= 1) return true
        val territories = nodes.map { it.territory.toSet() }
        for (i in territories.indices) {
            for (j in (i + 1) until territories.size) {
                if (territories[i].intersect(territories[j]).isNotEmpty()) {
                    return false
                }
            }
        }
        return true
    }
}

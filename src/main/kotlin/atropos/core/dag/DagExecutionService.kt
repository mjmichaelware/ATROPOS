/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.dag

import atropos.core.AtroposConfig
import atropos.core.AtroposRepoRootLocator
import atropos.core.agent.AgentContextCollector
import atropos.core.agent.AgentService
import atropos.core.dopamine.AutomaticDopamineExecutionListener
import atropos.core.memory.LocalMemoryStore
import atropos.core.orchestration.WaveExecutionRequest
import atropos.core.orchestration.WaveNodeSynthesizer
import atropos.core.planning.ExecutionEvidence
import atropos.core.planning.InternalPlanningGraphPlugin
import atropos.core.planning.PartitionClusterManager
import atropos.core.planning.StepEvidenceLog
import atropos.core.policy.BoundedAgencyGate
import atropos.core.policy.ExecutionPolicyEngine
import atropos.core.provider.ProviderOnboardingService
import atropos.core.provider.ProviderTruthService
import atropos.core.territory.TerritoryGrantService
import atropos.core.territory.TerritoryService
import atropos.core.territory.TerritoryStore
import atropos.core.verification.VerifiedCompletionGate
import atropos.core.worktree.IsolatedWorktreeService
import atropos.core.worktree.WorktreeRecord
import java.nio.file.Path
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * Runs the steps of a graph.
 *
 * One step goes through [DagNodeStepRunner], which stores its outcome. A whole graph is that,
 * repeated for every step that becomes ready, each tried once. Nothing here reports a step as done
 * because something was prepared for it: a command step is done when its command ran and ended well.
 */
class DagExecutionService(
    private val config: AtroposConfig = AtroposConfig.load(),
    private val repoRoot: Path = AtroposRepoRootLocator.resolve(),
    private val worktreeService: IsolatedWorktreeService = IsolatedWorktreeService(repoRoot),
    private val territoryService: TerritoryGrantService = TerritoryGrantService(TerritoryService(TerritoryStore(repoRoot))),
    private val partitionManager: PartitionClusterManager = PartitionClusterManager(),
    private val completionGate: VerifiedCompletionGate = VerifiedCompletionGate(repoRoot = repoRoot),
    private val contractSynthesizer: WaveNodeSynthesizer = WaveNodeSynthesizer(repoRoot),
    private val dagStore: DagStore = DagStore(repoRoot),
    private val onboarding: ProviderOnboardingService = ProviderOnboardingService(),
    private val dopamineListener: AutomaticDopamineExecutionListener = AutomaticDopamineExecutionListener()
) {
    private val activeWorktrees = ConcurrentHashMap<String, WorktreeRecord>()
    private val planningGraph = InternalPlanningGraphPlugin(repoRoot, dagStore)
    private val agencyGate = BoundedAgencyGate(ExecutionPolicyEngine(repoRoot), territoryService)
    private val providerTruth by lazy { ProviderTruthService(config, onboarding = onboarding) }
    private val providerSteps by lazy {
        DagProviderNodeExecutor(
            repoRoot = repoRoot,
            agentService = AgentService(config, collector = AgentContextCollector(repoRoot = repoRoot), onboarding = onboarding),
            memoryStore = LocalMemoryStore(repoRoot.resolve(".atropos/memory").toFile()),
            finisher = DagNodeFinisher(planningGraph),
            providerTruth = providerTruth
        )
    }
    private val commands = DagWorktreeCommandRunner(repoRoot, dagStore, worktreeService, agencyGate) { nodeId, record ->
        if (record == null) activeWorktrees.remove(nodeId) else activeWorktrees[nodeId] = record
    }
    private val steps = DagNodeStepRunner(
        repoRoot = repoRoot,
        store = dagStore,
        planningGraph = planningGraph,
        territoryGrants = territoryService,
        agencyGate = agencyGate,
        commands = commands,
        checks = DagNodeCheckEvaluator(repoRoot, agencyGate, territoryService),
        providerSteps = { providerSteps },
        selectedProvider = { providerTruth.snapshot().selectedProvider }
    )

    /** Runs one step, when it is ready, and stores its outcome. */
    fun evaluateNode(dagId: String, nodeId: String): DagNodeExecutionResult {
        val lock = dagStore.tryLock()
            ?: return DagNodeExecutionResult(nodeId, DagNodeState.BLOCKED, false, "DAG lock held by another instance")
        return lock.use {
            val dag = dagStore.readDag(dagId)
                ?: return@use DagNodeExecutionResult(nodeId, DagNodeState.FAILED, false, "DAG not found: $dagId")
            val node = dag.findNode(nodeId)
                ?: return@use DagNodeExecutionResult(nodeId, DagNodeState.FAILED, false, "node not found in DAG $dagId: $nodeId")
            if (dag.findReadyNodes().none { it.id == nodeId }) {
                return@use DagNodeExecutionResult(nodeId, node.state, false, "node is not ready: ${node.state}")
            }
            steps.run(node).also { dopamineListener.onDagNodeCompleted(node, it) }
        }
    }

    /** Runs every step that is or becomes ready. A step is tried once, so this always ends. */
    fun evaluateDag(dagId: String): DagExecutionResult {
        val results = linkedMapOf<String, DagNodeExecutionResult>()
        while (true) {
            val dag = dagStore.readDag(dagId)
                ?: return DagExecutionResult(dagId, false, 0, 0, 0, "DAG not found: $dagId", results.values.toList())
            val next = partitionManager.partition(dag).flatMap { it.nodeIds }.firstOrNull { it !in results }
                ?: return summary(dag, results.values.toList())
            results[next] = evaluateNode(dagId, next)
        }
    }

    private fun summary(dag: DagDefinition, results: List<DagNodeExecutionResult>): DagExecutionResult {
        val count = dag.nodes.groupingBy { it.state }.eachCount()
        val completed = count[DagNodeState.COMPLETE] ?: 0
        val failed = count[DagNodeState.FAILED] ?: 0
        val blocked = count[DagNodeState.BLOCKED] ?: 0
        val settled = completed + (count[DagNodeState.NOT_APPLICABLE] ?: 0) + (count[DagNodeState.CANCELLED] ?: 0)
        return DagExecutionResult(
            dagId = dag.id,
            ok = settled == dag.nodes.size && completed > 0,
            completedNodes = completed,
            failedNodes = failed,
            blockedNodes = blocked,
            message = "DAG evaluated: $completed completed, $failed failed, $blocked blocked out of ${dag.nodes.size}",
            nodeResults = results
        )
    }

    fun rollbackNode(nodeId: String): Boolean =
        activeWorktrees[nodeId]?.let { worktreeService.rollback(it.id).ok } ?: false

    fun getActiveWorktree(nodeId: String): WorktreeRecord? = activeWorktrees[nodeId]

    fun createDag(label: String, nodes: List<DagNode>, projectId: String? = null): DagDefinition =
        dagStore.createDag(label, nodes, projectId)

    fun readDag(dagId: String): DagDefinition? = dagStore.readDag(dagId)

    fun listDags(): List<DagDefinition> = dagStore.listDags()

    fun readNode(nodeId: String): DagNode? = dagStore.readNode(nodeId)

    fun status(dagId: String): DagStatus? {
        val dag = dagStore.readDag(dagId) ?: return null
        val readyNodes = dag.findReadyNodes()
        return DagStatus(
            dagId = dagId,
            totalNodes = dag.nodes.size,
            completedNodes = dag.nodes.count { it.state == DagNodeState.COMPLETE },
            failedNodes = dag.nodes.count { it.state == DagNodeState.FAILED },
            blockedNodes = dag.nodes.count { it.state == DagNodeState.BLOCKED },
            pendingNodes = dag.nodes.count { it.state in setOf(DagNodeState.PENDING, DagNodeState.READY) },
            runningNodes = dag.nodes.count { it.state in setOf(DagNodeState.CLAIMED, DagNodeState.RUNNING, DagNodeState.VERIFYING) },
            readyNodes = readyNodes.map { it.id },
            message = "DAG $dagId: ${dag.nodes.size} nodes"
        )
    }

    fun recoverStaleClaims(): Int {
        val dags = dagStore.listDags()
        var recovered = 0
        val now = java.time.Instant.now()
        for (dag in dags) {
            for (node in dag.nodes) {
                if (node.state == DagNodeState.CLAIMED && node.claimExpiresAt != null && node.claimExpiresAt.isBefore(now)) {
                    dagStore.writeNode(
                        node.copy(
                            state = DagNodeState.READY,
                            claimToken = null,
                            claimExpiresAt = null,
                            lastMessage = "stale claim recovered"
                        )
                    )
                    recovered++
                }
            }
        }
        return recovered
    }

    /** Synthesizes, runs and judges the steps of one wave, each in its own worktree, and merges what passed. */
    fun executeWaveBatchWithContext(
        dagId: String,
        waveNodes: List<DagNode>,
        request: WaveExecutionRequest
    ): Map<String, DagNodeExecutionResult> {
        val shared = waveNodes.flatMap { it.territory.toSet() }.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        if (shared.isNotEmpty()) {
            val reason = "territory overlap detected in wave of $dagId: ${shared.joinToString(", ")}"
            return waveNodes.associate { it.id to DagNodeExecutionResult(it.id, DagNodeState.BLOCKED, false, reason) }
        }
        return waveNodes.associate { it.id to executeWaveNode(it, request) }
    }

    private fun executeWaveNode(node: DagNode, request: WaveExecutionRequest): DagNodeExecutionResult {
        fun failed(reason: String) = DagNodeExecutionResult(node.id, DagNodeState.FAILED, false, reason)
        val created = worktreeService.createWorktree(jobId = node.id, territory = node.territory)
        val worktree = created.record ?: return failed("worktree creation failed: ${created.message}")
        activeWorktrees[node.id] = worktree
        try {
            val made = contractSynthesizer.synthesizeNode(node, worktree.worktreePath, request)
            if (!made.success) return failed(made.message)
            val ran = if (node.action in DagWorktreeCommandRunner.COMMANDS) commands.runIn(node, worktree.worktreePath) else null
            if (ran != null && !ran.ok) return ran
            val result = ran?.result ?: made.message
            StepEvidenceLog(worktree.worktreePath).append(
                node.id, ExecutionEvidence(node.id, StepEvidenceLog.COMPLETION, result.take(400), node.expectedOutputs)
            )
            // The gate judges the step as it is after the work, where the work is.
            val report = completionGate.forWorktree(worktree.worktreePath)
                .evaluateNode(node.copy(result = result, finishedAt = Instant.now()))
            if (!report.canComplete) return failed("completion gate failed: ${report.message}")
            if (ran == null) {
                node.expectedOutputs.forEach { worktreeService.intentToAdd(worktree.id, it) }
                val merged = worktreeService.verifyAndMerge(worktree.id)
                if (!merged.ok) return failed("verify and merge failed: ${merged.message}")
            }
            return DagNodeExecutionResult(node.id, DagNodeState.COMPLETE, true, "node completed successfully", result)
        } finally {
            activeWorktrees.remove(node.id)
            worktreeService.removeWorktree(worktree.id)
        }
    }
}

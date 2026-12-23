package atropos.core.planning

import atropos.core.AtroposRepoRootLocator
import atropos.core.dag.DagNodeState
import atropos.core.dag.DagStore
import java.nio.file.Path

class InternalPlanningGraphPlugin(
    private val repoRoot: Path = AtroposRepoRootLocator.resolve(),
    private val store: DagStore = DagStore(repoRoot),
    private val readinessCalculator: InternalReadinessCalculator = InternalReadinessCalculator()
) : PlanningGraphPlugin {
    private val evidenceLog = StepEvidenceLog(repoRoot)
    private val transitionService = GraphTransitionService(store)

    override fun getReadyNodes(projectId: String, graphVersion: String): List<ReadyNode> {
        val dag = store.readDag(graphVersion) ?: return emptyList()
        return readinessCalculator.readyNodes(dag).map { node ->
            ReadyNode(
                projectId = dag.projectId ?: projectId,
                graphVersion = dag.id,
                nodeId = node.id,
                label = node.label,
                territory = Territory(readPaths = node.territory, writePaths = node.territory),
                dependencies = node.dependencies,
                action = node.action,
                actionPayload = node.actionPayload
            )
        }
    }

    override fun claimNode(nodeId: String, executorId: String, territory: Territory): NodeClaim {
        val node = store.claimNode(nodeId, executorId)
            ?: return NodeClaim(false, nodeId, executorId, territory, reason = "unable to claim node")
        return NodeClaim(
            accepted = true,
            nodeId = nodeId,
            executorId = executorId,
            territory = territory,
            claimToken = node.claimToken,
            expiresAt = node.claimExpiresAt
        )
    }

    override fun submitEvidence(nodeId: String, evidence: ExecutionEvidence): EvidenceReceipt =
        EvidenceReceipt(nodeId, true, evidence.recordedAt, evidenceLog.append(nodeId, evidence).toString())

    override fun completeNode(nodeId: String, result: NodeResult) {
        val decision = transitionService.transition(nodeId, result)
        require(decision.accepted) { decision.reason }
    }
}

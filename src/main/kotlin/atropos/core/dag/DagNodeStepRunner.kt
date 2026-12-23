/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.dag

import atropos.core.planning.GraphClaimService
import atropos.core.planning.NodeResult
import atropos.core.planning.PlanningGraphPlugin
import atropos.core.planning.Territory
import atropos.core.policy.ActionActor
import atropos.core.policy.AgencyDisposition
import atropos.core.policy.BoundedAgencyGate
import atropos.core.security.ProtectedPathPolicy
import atropos.core.territory.GrantResult
import atropos.core.territory.TerritoryGrantService
import java.nio.file.Path

/**
 * Takes one ready step from claim to a stored outcome.
 *
 * Claim it, get its territory and its permission, do the work, store what happened. Every way out
 * after the claim stores a final state, so a graph always moves on and never offers the same step
 * again for ever.
 */
class DagNodeStepRunner(
    private val repoRoot: Path,
    private val store: DagStore,
    private val planningGraph: PlanningGraphPlugin,
    private val territoryGrants: TerritoryGrantService,
    private val agencyGate: BoundedAgencyGate,
    private val commands: DagWorktreeCommandRunner,
    private val checks: DagNodeCheckEvaluator,
    private val providerSteps: () -> DagProviderNodeExecutor,
    private val selectedProvider: () -> String?
) {
    private val claims = GraphClaimService(planningGraph)
    private val finisher = DagNodeFinisher(planningGraph)
    private val territory = DagStepTerritory(repoRoot)
    private val fileSteps =
        DagNodeFileMutationExecutor(store, finisher, territory::resolve, territory::violation, ProtectedPathPolicy(repoRoot))

    fun run(node: DagNode): DagNodeExecutionResult {
        if (node.state != DagNodeState.READY && node.state != DagNodeState.PENDING) {
            return DagNodeExecutionResult(node.id, node.state, false, "node already in state ${node.state}")
        }
        val bounds = Territory(node.territory, node.territory, NEVER_TOUCHED)
        val claim = claims.claim(node.id, EXECUTOR, bounds)
        if (!claim.accepted) {
            return DagNodeExecutionResult(node.id, node.state, false, claim.reason ?: "cannot claim node (concurrent execution)")
        }
        val claimed = store.readNode(node.id)
            ?: return DagNodeExecutionResult(node.id, node.state, false, "claimed node disappeared")
        return try {
            refusal(node)?.let { return stored(claimed, blocked(node, it)) }
            when (node.action) {
                DagNodeAction.CREATE_FILE, DagNodeAction.EDIT_FILE -> fileSteps.execute(claimed, node)
                DagNodeAction.PROVIDER_CALL -> providerSteps().execute(claimed, node, store)
                DagNodeAction.POLICY_CHECK, DagNodeAction.SECRET_CHECK, DagNodeAction.TERRITORY_CHECK ->
                    stored(claimed, check(node))
                in DagWorktreeCommandRunner.COMMANDS -> stored(claimed, commands.run(claimed))
                else -> stored(claimed, blocked(node, "no executor can run a ${node.action} step"))
            }
        } catch (failure: Exception) {
            val reason = "step stopped: ${failure.message ?: failure.javaClass.simpleName}"
            // The executor may have stored an outcome before it stopped; that one stands.
            DagNodeExecutionResult(node.id, DagNodeState.FAILED, false, reason, reason)
                .also { runCatching { stored(claimed, it) } }
        }
    }

    /** Why this step may not run, or null. A step that declared no territory gets none and cannot run. */
    private fun refusal(node: DagNode): String? {
        val actor = ActionActor.HierarchyNode(role = EXECUTOR, nodeId = node.id)
        val proposal = DagNodeProposals.forNode(
            action = node.action,
            actionPayload = node.actionPayload,
            territory = node.territory,
            repoRoot = repoRoot,
            actor = actor,
            providerId = if (node.action == DagNodeAction.PROVIDER_CALL) selectedProvider() else null
        ) ?: return null
        if (node.action != DagNodeAction.PROVIDER_CALL) {
            val grant = territoryGrants.grantToNode(ActionActor.HumanOwner, actor, node.territory)
            if (grant is GrantResult.Refused) return grant.reason
        }
        val decision = agencyGate.evaluate(proposal)
        return if (decision.disposition == AgencyDisposition.ALLOWED) null else decision.reason
    }

    private fun check(node: DagNode): DagNodeExecutionResult {
        val outcome = checks.evaluate(node, ActionActor.HierarchyNode(role = EXECUTOR, nodeId = node.id))
        val state = if (outcome.passed) DagNodeState.COMPLETE else DagNodeState.FAILED
        return DagNodeExecutionResult(node.id, state, outcome.passed, outcome.detail, outcome.detail)
    }

    private fun blocked(node: DagNode, reason: String) =
        DagNodeExecutionResult(node.id, DagNodeState.BLOCKED, false, reason, reason)

    private fun stored(claimed: DagNode, outcome: DagNodeExecutionResult): DagNodeExecutionResult {
        finisher.complete(
            claimed,
            NodeResult(
                nodeId = claimed.id,
                success = outcome.ok,
                message = outcome.message,
                finalState = outcome.state,
                result = outcome.result ?: outcome.message,
                failureReason = if (outcome.ok) null else outcome.message
            ),
            relatedPaths = claimed.expectedOutputs
        )
        return outcome
    }

    private companion object {
        const val EXECUTOR = "dag-executor"
        val NEVER_TOUCHED = listOf(".git", ".gradle", "build", ".atropos/secrets")
    }
}

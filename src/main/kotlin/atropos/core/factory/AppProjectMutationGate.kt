package atropos.core.factory

import atropos.core.policy.ActionActor
import atropos.core.policy.ActionProposal
import atropos.core.policy.AgencyDisposition
import atropos.core.policy.BoundedAgencyGate
import atropos.core.policy.PolicyActionClass
import atropos.core.AtroposRepoRootLocator
import atropos.core.director.DirectorService
import atropos.core.director.DirectorStore
import atropos.core.policy.ExecutionPolicyEngine
import atropos.core.territory.TerritoryGrantService
import atropos.core.territory.TerritoryService
import atropos.core.territory.TerritoryStore
import java.nio.file.Path
import java.nio.file.LinkOption
import java.nio.file.Files

/** Adapts the existing agency policy to the one bounded new-repository root. */
class AppProjectMutationGate(
    private val repoRoot: Path = AtroposRepoRootLocator.resolve(),
    private val agency: BoundedAgencyGate = localAgency(repoRoot)
) : AppProjectMutationAuthorizer {
    override fun requireAllowed(repoRoot: Path, target: Path) {
        val root = repoRoot.toAbsolutePath().normalize()
        val configuredRoot = this.repoRoot.toAbsolutePath().normalize()
        require(root == configuredRoot) { "app project mutation root does not match configured policy root" }
        val normalizedTarget = target.toAbsolutePath().normalize()
        require(normalizedTarget.startsWith(root)) { "app project mutation escaped repository root" }
        val realRoot = root.toRealPath()
        val existingAncestor = nearestExistingAncestor(normalizedTarget)
        require(existingAncestor.toRealPath().startsWith(realRoot)) {
            "app project mutation escaped repository root through a symbolic link"
        }
        val relative = root.relativize(normalizedTarget).toString()
        val dispatcher = ActionActor.HumanOwner
        val worker = ActionActor.HierarchyNode("factory-worker", "factory-${target.fileName}")
        val territory = TerritoryGrantService(
            service = TerritoryService(TerritoryStore(root), DirectorService(DirectorStore(root), root)),
            rootPrefix = ".atropos/generated-projects"
        )
        val grant = territory.grantToNode(dispatcher, worker, listOf(relative))
        require(grant is atropos.core.territory.GrantResult.Granted) {
            "factory territory refused before mutation: ${(grant as? atropos.core.territory.GrantResult.Refused)?.reason}"
        }
        val decision = agency.evaluate(
            ActionProposal(
                id = "factory-mutation-${target.fileName}",
                actionClass = PolicyActionClass.FILE_MUTATION,
                actor = worker,
                targetPaths = listOf(relative),
                metadata = mapOf("owner" to "app-factory", "territory" to ".atropos/generated-projects")
            )
        )
        require(decision.disposition == AgencyDisposition.ALLOWED) {
            "app project mutation refused: ${decision.reason}"
        }
    }

    private fun nearestExistingAncestor(path: Path): Path {
        var current: Path? = path
        while (current != null && !Files.exists(current, LinkOption.NOFOLLOW_LINKS)) {
            current = current.parent
        }
        return current ?: error("app project mutation has no existing repository ancestor")
    }

    internal companion object {
        /** The policy and territory of [repoRoot] itself, not of wherever this process was started. */
        fun localAgency(repoRoot: Path): BoundedAgencyGate {
            val root = repoRoot.toAbsolutePath().normalize()
            val director = DirectorService(DirectorStore(root), root)
            val territory = TerritoryGrantService(
                service = TerritoryService(TerritoryStore(root), director),
                rootPrefix = ".atropos/generated-projects"
            )
            return BoundedAgencyGate(
                policyEngine = ExecutionPolicyEngine(root),
                territory = territory
            )
        }
    }
}

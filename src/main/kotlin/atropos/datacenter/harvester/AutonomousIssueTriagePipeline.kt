package atropos.datacenter.harvester

import atropos.core.benchmark.RoleFederationState
import atropos.core.policy.BoundedProcessRunner
import atropos.core.supremacy.OpenCoreAirGapController
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path

/** Tries to solve an issue inside a checkout of its project. */
fun interface IssueSolver {
    fun solve(issue: IssueRecord, checkout: Path): RoleFederationState
}

/** Puts the code of a repository into an empty folder. Returns why it could not, or null. */
fun interface RepositoryCheckout {
    fun fetch(repoUrl: String, into: Path): String?
}

/**
 * Tries a harvested issue in a throwaway checkout of its project.
 *
 * Solving takes models that write and judge code, so it is a slot. While none is connected nothing
 * is fetched and the result says that no attempt was made.
 */
class AutonomousIssueTriagePipeline(
    private val solver: IssueSolver? = null,
    private val checkout: RepositoryCheckout = RepositoryCheckout { url, into -> shallowClone(url, into) }
) {
    fun triage(issue: IssueRecord): TriageResult {
        val connected = solver ?: return notAttempted(issue, "no solver is connected")
        val started = System.nanoTime()
        val worktree = Files.createTempDirectory("atropos-triage-")
        return try {
            val repoUrl = "https://${issue.platform.lowercase()}.com/${issue.repository}.git"
            checkout.fetch(repoUrl, worktree)?.let { return notAttempted(issue, "no checkout: $it") }
            val state = connected.solve(issue, worktree)
            TriageResult(
                issueId = issue.issueId,
                repository = issue.repository,
                attempted = true,
                success = state.auditPassed,
                generatedPatchDiff = state.candidatePatchDiff.orEmpty(),
                verificationLog = "${state.currentRole}: ${state.detail}",
                executionTimeMs = (System.nanoTime() - started) / 1_000_000
            )
        } catch (failure: Exception) {
            notAttempted(issue, "the attempt stopped: ${failure.message ?: failure.javaClass.simpleName}")
        } finally {
            worktree.toFile().deleteRecursively()
        }
    }

    private fun notAttempted(issue: IssueRecord, reason: String) =
        TriageResult(issue.issueId, issue.repository, false, false, "", "NOT ATTEMPTED: $reason", 0)

    private companion object {
        fun shallowClone(repoUrl: String, into: Path): String? {
            OpenCoreAirGapController.assertNetworkCallPermitted(URI(repoUrl))
            val clone = BoundedProcessRunner().run(
                command = listOf("git", "clone", "--quiet", "--depth", "1", "--", repoUrl, into.toString()),
                directory = into,
                timeoutMillis = 300_000L,
                maxOutputBytes = 65_536,
                maxOutputLines = 200
            )
            return if (clone.exitCode == 0) null else "git clone ended with ${clone.exitCode}"
        }
    }
}

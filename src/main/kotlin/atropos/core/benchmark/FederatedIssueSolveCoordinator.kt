/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.benchmark

import atropos.core.provider.CrossProviderCritiqueEngine
import java.nio.file.Files
import java.nio.file.Path

enum class AgentRoleType {
    REPO_SCOUT,
    BUG_REPRODUCER,
    PATCH_SYNTHESIZER,
    REGRESSION_AUDITOR
}

/** Where a solve stands. [currentRole] is the role that stopped, or the auditor when all four passed. */
data class RoleFederationState(
    val issueId: String,
    val currentRole: AgentRoleType,
    val contextFiles: List<String>,
    val reproducerVerified: Boolean,
    val candidatePatchDiff: String?,
    val auditPassed: Boolean,
    val detail: String = ""
)

/** Writes a unified diff that fixes an issue, given the files it may read. Null means no answer. */
fun interface PatchAuthor {
    fun write(issueId: String, issueText: String, reproducer: String, files: Map<String, String>): String?
}

/**
 * Scout, reproduce, patch, audit: each role hands on only what it really has.
 *
 * A patch comes out only when the issue was reproduced, the patch made it go away, and a reviewer
 * that did not write it agreed. Otherwise the state names the role that stopped and why.
 */
class FederatedIssueSolveCoordinator(
    private val repoRoot: Path,
    private val reproducers: ReproducingTestSynthesizer,
    private val critiqueEngine: CrossProviderCritiqueEngine,
    private val patchAuthor: PatchAuthor? = null,
    private val authorProviderId: String,
    private val auditorProviderId: String
) {
    /** The files the issue names that exist in the project. */
    fun stepScout(problemStatement: String): List<String> =
        PATH.findAll(problemStatement).map { it.value.trim('.', '/') }.distinct().filter { name ->
            val file = repoRoot.resolve(name).normalize()
            file.startsWith(repoRoot.normalize()) && Files.isRegularFile(file)
        }.toList()

    fun solve(issueId: String, problemStatement: String): RoleFederationState {
        val files = stepScout(problemStatement)
        fun stopped(role: AgentRoleType, detail: String, reproduced: Boolean = false, patch: String? = null) =
            RoleFederationState(issueId, role, files, reproduced, patch, false, detail)

        if (files.isEmpty()) return stopped(AgentRoleType.REPO_SCOUT, "the issue names no file of this project")
        val script = reproducers.synthesizeMinimalReproducer(issueId, problemStatement, files)
            ?: return stopped(AgentRoleType.BUG_REPRODUCER, "no reproducer was written")
        val baseline = reproducers.executeBaselineValidation(script)
        if (baseline.status != ReproducerStatus.CONFIRMED_FAILURE) {
            return stopped(AgentRoleType.BUG_REPRODUCER, "not reproduced: ${baseline.status} ${baseline.failureOutput.take(200)}".trim())
        }
        val written = patchAuthor?.write(issueId, problemStatement, script, files.associateWith { Files.readString(repoRoot.resolve(it)) })
        if (written.isNullOrBlank()) return stopped(AgentRoleType.PATCH_SYNTHESIZER, "no patch was written", reproduced = true)
        val patch = critiqueEngine.filterStrictMinimalPatch(written)
        val check = reproducers.verifyPatchEliminatesBug(script, patch)
        if (!check.fixed) return stopped(AgentRoleType.PATCH_SYNTHESIZER, check.detail, true, patch)
        val verdict = critiqueEngine.dispatchAudit(
            critiqueEngine.prepareDensePacket(issueId, files.associateWith { Files.readString(repoRoot.resolve(it)) }, patch),
            auditorProviderId = auditorProviderId,
            authorProviderId = authorProviderId
        )
        return RoleFederationState(
            issueId, AgentRoleType.REGRESSION_AUDITOR, files, true, patch, verdict.approved, verdict.critiqueNotes
        )
    }

    private companion object {
        val PATH = Regex("""[A-Za-z0-9_./-]*[A-Za-z0-9_-]\.[A-Za-z0-9]+""")
    }
}

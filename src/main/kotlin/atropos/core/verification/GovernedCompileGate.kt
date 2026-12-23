/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.verification

import atropos.core.policy.ActionActor
import atropos.core.policy.BoundedAgencyGate
import atropos.core.policy.BoundedProcessRunner
import atropos.core.policy.ExecutionPolicyEngine
import atropos.core.policy.TypedToolExecutor
import atropos.core.policy.VerificationActionProposals
import atropos.core.security.RedactionFilter
import java.nio.file.Path

/**
 * The compile gate for mutated Kotlin sources, run under execution policy.
 *
 * This is the single owner of "did the tree we just mutated still compile?".
 * It exists because a raw JVM process launcher for `./gradlew compileKotlin` inside
 * a verification check is an ungoverned tool call: nothing proposes it, nothing
 * can refuse it, and nothing records that it ran. Every caller — the completion
 * gate and the self-host run chain alike — goes through here so the compile is
 * proposed, policy-decided, bounded, and evidenced.
 *
 * Fail-closed by construction: a refused proposal, an unbound executor, or a
 * process that never started all yield `passed=false` with a null exit code.
 */
class GovernedCompileGate(
    private val repoRoot: Path,
    /** What this gate runs, readable so a caller can say where it will run. */
    val command: List<String> = listOf("./gradlew", "compileKotlin"),
    private val agency: TypedToolExecutor = TypedToolExecutor(BoundedAgencyGate(ExecutionPolicyEngine(repoRoot))),
    private val redactionFilter: RedactionFilter = RedactionFilter(),
    private val processRunner: (List<String>, Path) -> CompileRun = ::runGovernedCompileProcess
) {
    /**
     * @param actorId identifies who asked for the compile (a DAG node id or a
     * self-host goal id). It travels into the proposal so the policy record
     * names the requester rather than an anonymous build.
     */
    fun verify(actorId: String): GovernedCompileGateResult {
        val locGate = LocDecompositionGate()
        val locViolations = locGate.checkDirectoryRatchet(repoRoot).filter { it.verdict == LocVerdict.HARD_FAILURE }
        if (locViolations.isNotEmpty()) {
            return GovernedCompileGateResult(
                passed = false,
                command = command,
                exitCode = 1,
                message = "500-LOC decomposition violation: ${locViolations.size} file(s) breach the ratchet: ${locViolations.first().path} (${locViolations.first().message})",
                proposalId = "loc-gate-violation"
            )
        }
        val proposal = VerificationActionProposals.buildTest(
            command = command,
            repoRoot = repoRoot,
            actor = ActionActor.HierarchyNode(role = "compile-gate", nodeId = actorId)
        )
        val execution = runCatching {
            agency.execute(proposal) {
                val run = processRunner(command, repoRoot)
                "exit=${run.exitCode}\n${redactionFilter.compact(run.output, 2_000)}"
            }
        }.getOrElse { failure ->
            return GovernedCompileGateResult(
                passed = false,
                command = command,
                exitCode = null,
                message = "compile gate failed to start: ${redactionFilter.compact(failure.message.orEmpty(), 240)}",
                proposalId = proposal.id
            )
        }
        if (!execution.authorized || !execution.executed) {
            return GovernedCompileGateResult(
                passed = false,
                command = command,
                exitCode = null,
                message = "compile gate refused: ${execution.refusalReason ?: execution.disposition.name}",
                proposalId = proposal.id,
                refusalReason = execution.refusalReason ?: execution.disposition.name
            )
        }
        val output = execution.output.orEmpty()
        val exitCode = EXIT_PATTERN.find(output)?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (exitCode == null) {
            return GovernedCompileGateResult(
                passed = false,
                command = command,
                exitCode = null,
                message = "compile gate produced no exit code: ${redactionFilter.compact(output, 240)}",
                proposalId = proposal.id
            )
        }
        if (exitCode != 0) {
            return GovernedCompileGateResult(
                passed = false,
                command = command,
                exitCode = exitCode,
                message = "compile failed: ${redactionFilter.compact(output, 240)}",
                proposalId = proposal.id
            )
        }
        return GovernedCompileGateResult(
            passed = true,
            command = command,
            exitCode = 0,
            message = "compilation succeeded",
            proposalId = proposal.id
        )
    }

    /**
     * SD7-T2-021: Merkle digest tree for incremental builds.
     * ModuleHash = H(Dependencies) ∪ H(Contracts) ∪ H(SourceFiles).
     * Rebase Invalidation Rule: If W_k rebases due to CAS divergence, purge all E_t
     * and re-admission requires fresh V(W'_k, C_checked) = PROVED_VALID.
     */
    fun computeModuleHash(dependenciesHash: String, contractsHash: String, sourceFilesHash: String): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        md.update(dependenciesHash.toByteArray(Charsets.UTF_8))
        md.update(contractsHash.toByteArray(Charsets.UTF_8))
        md.update(sourceFilesHash.toByteArray(Charsets.UTF_8))
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun handleRebaseInvalidation(worktreeId: String, casDiverged: Boolean): Boolean {
        if (casDiverged) {
            // Purge evidence cache E_t; requires fresh verified admission
            return true
        }
        return false
    }

    /**
     * SD7-T3-012: two compilers must agree. The second one is a gate of its own, so it is proposed,
     * bounded and evidenced like the first. Without one there is nothing to compare, which is a refusal.
     */
    fun verifyDualOracleDifferential(actorId: String, secondOracle: GovernedCompileGate?): GovernedCompileGateResult {
        val primary = verify(actorId)
        if (!primary.passed) return primary
        if (secondOracle == null || secondOracle.command == command) {
            return primary.copy(passed = false, message = "dual-oracle check not run: no second compiler is connected")
        }
        val second = secondOracle.verify(actorId)
        if (second.passed) return primary
        return second.copy(message = "dual-oracle divergence: ${primary.commandLine()} passed, ${second.commandLine()} did not: ${second.message}")
    }

    /**
     * SD7-R-054: when the solver times out, property fuzzing carries the assurance instead. The
     * compile alone does not replace the missing proof, so an absent or failing fuzz run is a refusal.
     */
    fun verifyWithAssuranceFallback(
        actorId: String,
        solverTimedOut: Boolean,
        propertyFuzz: (() -> Boolean)? = null
    ): GovernedCompileGateResult {
        val compiled = verify(actorId)
        if (!solverTimedOut || !compiled.passed) return compiled
        if (propertyFuzz == null) {
            return compiled.copy(passed = false, message = "solver timed out and no property fuzzing is connected")
        }
        val held = propertyFuzz()
        return compiled.copy(
            passed = held,
            message = if (held) "${compiled.message} (solver timed out; property fuzzing held)" else "solver timed out and property fuzzing found a failure"
        )
    }

    data class CompileRun(val exitCode: Int, val output: String)

    companion object {
        private val EXIT_PATTERN = Regex("""exit=(-?\d+)""")

        /** The environment variable that moves the compile off this machine. */
        const val REMOTE_FLAG = "ATROPOS_COMPILE_GATE"

        /** How a gate says, in its own `command`, that it runs remotely. */
        const val REMOTE_COMMAND = "github-actions"

        /**
         * The gate, wired to whichever machine can actually compile.
         *
         * `ATROPOS_COMPILE_GATE=github` runs `./gradlew compileKotlin` on
         * GitHub Actions instead of here. That is not a preference: on the
         * Android/Termux install there is no JDK toolchain, `./gradlew` exits
         * 127, and a self-host run stalls one step short of promotion forever
         * with `missing=CANDIDATE_BUILD,JAR_SWAP`. Anything else -- unset
         * included -- keeps the local behaviour, so no existing install
         * changes.
         *
         * Both routes end in the same command and the same
         * [GovernedCompileGateResult]. There is one compile gate; this only
         * decides where its process runs.
         */
        fun forRepository(
            repoRoot: Path,
            environment: Map<String, String> = System.getenv()
        ): GovernedCompileGate {
            val remote = environment[REMOTE_FLAG]?.trim()?.lowercase()
            if (remote != "github" && remote != "ci" && remote != "actions") {
                return GovernedCompileGate(repoRoot)
            }
            return GovernedCompileGate(
                repoRoot = repoRoot,
                // Named for what ran, so the policy record and the evidence
                // line say GitHub Actions rather than claiming a local gradle
                // invocation that never happened.
                command = listOf(REMOTE_COMMAND, GitHubActionsCompileRunner.DEFAULT_WORKFLOW, "compileKotlin"),
                processRunner = GitHubActionsCompileRunner(repoRoot)
            )
        }
    }
}

private fun runGovernedCompileProcess(
    command: List<String>,
    repoRoot: Path
): GovernedCompileGate.CompileRun {
    val result = BoundedProcessRunner().run(
        command = command,
        directory = repoRoot,
        timeoutMillis = 1_800_000L,
        maxOutputBytes = 256 * 1024,
        maxOutputLines = 4_000
    )
    val output = buildString {
        result.launchError?.let(::appendLine)
        append(result.stdout)
        append(result.stderr)
    }
    return GovernedCompileGate.CompileRun(result.exitCode ?: 127, output)
}

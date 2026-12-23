package atropos.core.verification

import atropos.core.AtroposConfig
import atropos.core.AtroposRepoRootLocator
import atropos.core.agent.AgentRunService
import atropos.core.auditor.AuditorService
import atropos.core.auditor.judgeCheck
import atropos.core.dag.DagNodeAction
import atropos.core.director.DirectorService
import atropos.core.director.DirectorStore
import atropos.core.factory.FactoryLineage
import atropos.core.dag.DagNode
import atropos.core.dag.DagNodeState
import atropos.core.dag.DagStore
import atropos.core.memory.LocalMemoryStore
import atropos.core.memory.MemoryKind
import atropos.core.policy.BoundedProcessRunner
import atropos.core.security.RedactionFilter
import atropos.core.security.SourceSecretScanner
import atropos.core.worktree.BoundedGitWorktreeCommandRunner
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import atropos.core.agent.WorkerCodeProposal
import atropos.core.toolchain.NativeToolchainRegistry
import atropos.core.toolchain.ToolchainResult
import atropos.core.governance.records.GovernanceRecords
import atropos.core.verification.balance.CheckRecorder
import atropos.core.verification.balance.CompletionClaim

class VerifiedCompletionGate(
    private val config: AtroposConfig = AtroposConfig.load(),
    private val repoRoot: Path = AtroposRepoRootLocator.resolve(),
    private val dagStore: DagStore = DagStore(repoRoot),
    private val runService: AgentRunService = AgentRunService(config),
    private val memoryStore: LocalMemoryStore? = runCatching {
        LocalMemoryStore(repoRoot.resolve(".atropos/memory").toFile())
    }.getOrNull(),
    private val auditorFactory: () -> atropos.core.auditor.AuditorService = { atropos.core.auditor.AuditorService(repoRoot) },
    private val clock: () -> Instant = { Instant.now() },
    private val gitRunner: BoundedGitWorktreeCommandRunner = BoundedGitWorktreeCommandRunner(),
    private val processRunner: BoundedProcessRunner = BoundedProcessRunner(),
    private val redactionFilter: RedactionFilter = RedactionFilter()
) {
    private val falseGreenGuard = FalseGreenGuard()
    private val antiOscillation = AntiOscillation()
    private val sourceSecretScanner = SourceSecretScanner(redactionFilter)
    private val checks = CompletionGateChecks(repoRoot, clock, processRunner, gitRunner, redactionFilter, sourceSecretScanner)
    private val evidence = CompletionGateEvidence(repoRoot, clock)
    private val factoryVerifier = FactoryCompletionVerifier(repoRoot, clock, gitRunner)
    private val goalInvariants = GoalInvariantSet(
        rootAuthorityHash = "runtime-goal-invariants",
        clauses = listOf(
            InvariantClause(
                clauseId = "no-secret-path-mutation",
                textHash = "runtime-goal-invariants",
                prohibition = true,
                targetPathPattern = ".atropos/secrets"
            )
        )
    )

    private var nativeToolchains: NativeToolchainRegistry = NativeToolchainRegistry
    private val tlcHarness: atropos.core.neurosymbolic.TlcModelCheckerHarness = atropos.core.neurosymbolic.TlcModelCheckerHarness()
    private val concolicInversion: ConcolicPathInversion = ConcolicPathInversion()
    private val heapResidualEvaluator: atropos.core.neurosymbolic.HeapResidualEvaluator = atropos.core.neurosymbolic.HeapResidualEvaluator()

    fun bindNativeToolchains(registry: NativeToolchainRegistry) {
        this.nativeToolchains = registry
    }

    fun evaluateNativeExitCode(result: ToolchainResult): Boolean {
        return result.exitCode == 0 && result.passed
    }

    fun evaluateTlcSpec(spec: String): Boolean = tlcHarness.check(spec)
    fun invertPath(path: String): String = concolicInversion.invert(path)
    fun evaluateHeapResidual(heapDump: String): Boolean = heapResidualEvaluator.evaluate(heapDump)

    fun mergeProviderProposals(proposals: List<WorkerCodeProposal>): ProviderProposalMergeReport {
        if (proposals.isEmpty()) return ProviderProposalMergeReport(false, emptyList(), "no provider proposals")
        val failures = proposals.filterNot { proposal ->
            proposal.accepted &&
                !proposal.proposalSha256.isNullOrBlank() &&
                proposal.patchPath != null &&
                java.nio.file.Files.isRegularFile(proposal.patchPath) &&
                proposal.verification?.passed == true
        }
        if (failures.isNotEmpty()) {
            return ProviderProposalMergeReport(
                false,
                failures.map { it.workerId },
                "proposal verification failed: ${failures.joinToString(",") { it.workerId }}"
            )
        }
        val paths = proposals.flatMap { proposal ->
            proposal.territory.map { it.replace('\\', '/').trim().trim('/') }
        }
        val overlap = paths.flatMapIndexed { index, left ->
            paths.drop(index + 1).mapNotNull { right ->
                if (left == right || left.startsWith("$right/") || right.startsWith("$left/")) "$left <> $right" else null
            }
        }.firstOrNull()
        if (overlap != null) return ProviderProposalMergeReport(false, emptyList(), "proposal territories overlap: $overlap")
        return ProviderProposalMergeReport(true, emptyList(), "${proposals.size} independently verified proposals admitted for merge")
    }

    /**
     * SD7-T2-023: Mathematical termination potential function:
     * Φ(Goal) = RemainingUnimplementedAtoms + OpenVerificationGaps + UnresolvedDiagnostics
     * Transition accepted iff Φ(t+1) < Φ(t).
     */
    fun computePotential(
        remainingUnimplementedAtoms: Int,
        openVerificationGaps: Int,
        unresolvedDiagnostics: Int
    ): Int {
        return remainingUnimplementedAtoms + openVerificationGaps + unresolvedDiagnostics
    }

    fun isPotentialMonotonicallyDescending(currentPotential: Int, previousPotential: Int): Boolean {
        return currentPotential < previousPotential
    }

    fun evaluateNode(node: DagNode): CompletionGateReport {
        val report = evaluateNodeInternal(node)
        // SD12-AF-07: every run is history a later completion claim must balance against.
        runCatching { CheckRecorder(repoRoot, runner = processRunner, clock = clock).record(report.gateResults.map { it.gateName to it.passed }) }
        val candidateFiles = (node.territory + node.expectedOutputs).map { repoRoot.resolve(it) }
        val memory = DefectMemory(repoRoot)
        if (!report.canComplete) {
            // SD12-TT-07 immune memory: code that failed its focused tests is a real defect. Keep it
            // as a permanent broken variant so every later version is checked against it.
            val testsFailed = report.gateResults.any { it.gateName == CompletionGateChecks.FOCUSED_TESTS && !it.passed }
            if (testsFailed) candidateFiles.filter { Files.isRegularFile(it) }.forEach { file ->
                runCatching { memory.remember(repoRoot.relativize(file).toString(), "failed focused tests for node ${node.id}", Files.readString(file)) }
            }
            return report
        }
        val oracle = MutationTestingOracle()
        // Only the tests may catch a broken version. Asking the whole gate again let its other
        // checks refuse every changed file, and each refusal counted as "caught by the tests".
        val runner = { checks.checkFocusedTests(node).passed }
        val regression = candidateFiles.filter { Files.isRegularFile(it) }.firstNotNullOfOrNull { file ->
            val original = Files.readString(file)
            memory.recall(repoRoot.relativize(file).toString()).firstOrNull { defect ->
                defect.source != original && try {
                    Files.writeString(file, defect.source)
                    runCatching { runner() }.getOrDefault(false)
                } finally {
                    Files.writeString(file, original)
                }
            }?.let { "${repoRoot.relativize(file)}: ${it.description}" }
        }
        if (regression != null) {
            return report.copy(canComplete = false, message = "Node completion blocked: checks accept a remembered defect ($regression)")
        }
        // Fail closed: an oracle that throws (baseline red, or score below its bar) is a refusal,
        // never a pass. Defaulting to 1.0 here previously turned every refusal into a green.
        val sensitivity = runCatching { oracle.evaluateMutationScore(worktree = repoRoot, testRunner = runner, sourceFiles = candidateFiles) }
        if (sensitivity.isFailure) {
            return report.copy(canComplete = false,
                message = "Node completion blocked: mutation check refused (${sensitivity.exceptionOrNull()?.message})")
        }
        val score = sensitivity.getOrThrow()
        if (score < 0.85) {
            return report.copy(canComplete = false, message = "Node completion blocked: mutation score $score < 0.85")
        }
        // SD12-TT-07: the same checks must accept behaviour-preserving rewrites of the code.
        val specificity = runCatching { oracle.evaluateSpecificity(repoRoot, runner, candidateFiles) }.getOrElse { 0.0 }
        runCatching { auditorFactory().judgeCheck(CheckQuality("node:${node.id}", score, specificity)) }
        return if (specificity != null && specificity < MutationTestingOracle.JUDGING_THRESHOLD) {
            report.copy(canComplete = false,
                message = "Node completion blocked: checks reject correct rewrites (specificity $specificity < ${MutationTestingOracle.JUDGING_THRESHOLD})")
        } else {
            report
        }
    }

    fun evaluateFactory(input: FactoryCompletionInput): CompletionGateReport =
        factoryVerifier.evaluateFactory(input)


    /** The same gate, judging the files of [worktree] instead of the project's own. */
    fun forWorktree(worktree: Path): VerifiedCompletionGate = VerifiedCompletionGate(
        config = config,
        repoRoot = worktree,
        dagStore = dagStore,
        runService = runService,
        memoryStore = memoryStore,
        clock = clock,
        gitRunner = gitRunner,
        processRunner = processRunner,
        redactionFilter = redactionFilter
    )

    fun evaluateNodeInternal(node: DagNode): CompletionGateReport {
        val gates = mutableListOf<GateResult>()
        gates.add(checks.checkBuildMatrix(node))
        gates.add(checks.checkImplementationExists(node))
        gates.add(checks.checkFocusedTests(node))
        gates.add(checks.checkDeterministicVerification(node))
        gates.add(checks.checkCompileGate(node))
        gates.add(checks.checkTerritoryAndSecrets(node))
        gates.add(evidence.checkAcceptanceEvidence(node))
        gates.add(checks.checkExpectedOutputs(node))
        gates.add(checks.checkUnresolvedDimensions(node))
        gates.add(evidence.checkAuditorFindings(node, auditorFactory))
        val mutationPath = node.actionPayload ?: node.expectedOutputs.firstOrNull().orEmpty()
        val invariantPasses = goalInvariants.validateMutation(
            path = mutationPath,
            isProhibitedAction = node.action in setOf(DagNodeAction.CREATE_FILE, DagNodeAction.EDIT_FILE)
        )
        gates.add(
            GateResult(
                node.id,
                invariantPasses,
                "Goal Invariants",
                if (invariantPasses) "mutation satisfies goal invariant set" else "mutation violates goal invariant set",
                clock()
            )
        )
        val falseGreen = falseGreenGuard.assess(node)
        val nonRepeating = antiOscillation.observe("${node.id}:${node.result.orEmpty()}")
        gates.add(
            GateResult(
                node.id,
                falseGreen.passed && nonRepeating,
                "False-Green Guard",
                when {
                    !falseGreen.passed -> falseGreen.reasons.joinToString("; ")
                    !nonRepeating -> "identical completion outcome repeated without new evidence"
                    else -> "completion claim has required structural evidence"
                },
                clock()
            )
        )

        val allPassed = gates.all { it.passed }
        return CompletionGateReport(
            nodeId = node.id,
            canComplete = allPassed,
            gateResults = gates,
            message = if (allPassed) "all gates passed" else "gates failed: ${gates.filter { !it.passed }.joinToString("; ") { "${it.gateName}: ${it.detail}" }}"
        )
    }

    fun canNodeComplete(nodeId: String): Boolean {
        val node = dagStore.readNode(nodeId) ?: return false
        val report = evaluateNode(node)
        return report.canComplete
    }

    /**
     * Completes [node] only through every gate. When a [claim] is made for the node's atom it must
     * also balance (SD12-AF-07); an unbalanced claim fails the node and the refusal is recorded.
     */
    fun markCompleteAfterVerification(node: DagNode, claim: CompletionClaim? = null): DagNodeState {
        val report = evaluateNode(node)
        if (!report.canComplete) return DagNodeState.FAILED
        if (claim != null) {
            val balance = falseGreenGuard.balance(claim, repoRoot)
            GovernanceRecords.sink.emit("completion_claim", mapOf(
                "atom" to claim.atomId, "node" to node.id, "commit" to claim.commit, "claimant" to claim.claimant,
                "balanced" to balance.balanced, "missing" to balance.missing
            ))
            if (!balance.balanced) return DagNodeState.FAILED
        }
        memoryStore?.rememberDetailed(
            kind = MemoryKind.VERIFICATION,
            title = "completion gate passed: ${node.id}",
            body = report.gateResults.joinToString("\n") { "${it.gateName}: ${if (it.passed) "PASS" else "FAIL"} - ${it.detail}" },
            tags = listOf("gate", "completion", "verified"),
            subjectType = "dag-node",
            subjectId = node.id
        )
        return DagNodeState.COMPLETE
    }

    fun reVerifyNode(dagId: String, nodeId: String): CompletionGateReport {
        val dag = dagStore.readDag(dagId) ?: return CompletionGateReport(nodeId, false, emptyList(), "DAG not found")
        val node = dag.findNode(nodeId) ?: return CompletionGateReport(nodeId, false, emptyList(), "node not found")
        return evaluateNode(node)
    }

    fun detectFalseCompletions(dagId: String): List<String> {
        val dag = dagStore.readDag(dagId) ?: return emptyList()
        val falseCompletions = mutableListOf<String>()
        for (node in dag.nodes) {
            if (node.state == DagNodeState.COMPLETE) {
                val report = evaluateNode(node)
                if (!report.canComplete) {
                    falseCompletions.add(node.id)
                }
            }
        }
        return falseCompletions
    }

    fun emitZeroEntropyProof(release: atropos.core.certificate.VerifiedRelease, outputDir: Path): Path {
        return atropos.core.certificate.ZeroEntropyCertificateEmitter().emit(release, outputDir)
    }

    /**
     * SD7-R-052: Zero-entropy constraint.
     * Blocks Phase-100 until a Zero-Entropy Proof Certificate exists whose proofs all still check
     * out and which was issued for the commit that is checked out now.
     */
    fun isPhase100Admitted(proofFile: Path?): Boolean {
        if (proofFile == null || !java.nio.file.Files.isRegularFile(proofFile)) return false
        val emitter = atropos.core.certificate.ZeroEntropyCertificateEmitter()
        val bundle = proofFile.resolveSibling(atropos.core.certificate.ZeroEntropyCertificateEmitter.BUNDLE_FILE)
        if (!emitter.validateProofBundle(bundle)) return false
        val commit = runCatching { atropos.core.certificate.CheckedOutCommit().of(repoRoot) }.getOrNull()
        return commit != null && emitter.readCertificate(proofFile)?.rootCommitHash == commit
    }
}

data class ProviderProposalMergeReport(
    val accepted: Boolean,
    val rejectedWorkerIds: List<String>,
    val reason: String
)

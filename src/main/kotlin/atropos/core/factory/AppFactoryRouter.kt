/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.factory

import atropos.core.assets.LocalAssetGenerator
import atropos.core.AtroposRepoRootLocator
import atropos.core.AtroposConfig
import atropos.core.memory.LocalMemoryStore
import atropos.core.orchestration.AutonomousWaveOrchestrator
import atropos.core.orchestration.ProviderWaveModel
import atropos.core.orchestration.WaveExecutionRequest
import atropos.core.orchestration.WaveModel
import atropos.core.paid.EmergencyPaidGate
import atropos.core.project.ProjectRegistry
import atropos.core.planning.InternalPlanningGraphService
import atropos.core.dag.DagStore
import atropos.core.journal.EventJournalService
import atropos.core.factory.FactoryLiveRepairAction
import atropos.core.provider.ProviderOnboardingService
import atropos.core.specgraph.DocumentReader
import atropos.core.specgraph.FoundrySteps
import atropos.core.specgraph.ProviderReaderSeats
import java.nio.file.Path

/**
 * AppFactoryRouter rewritten for autonomous wave execution.
 *
 * plan() converts a prompt into a typed WaveExecutionRequest.
 * runLocal() delegates synchronously to AutonomousWaveOrchestrator.execute().
 * Zero template paths remain reachable.
 */
class AppFactoryRouter(
    private val repoRoot: Path = AtroposRepoRootLocator.resolve(),
    private val memory: LocalMemoryStore? = runCatching {
        LocalMemoryStore(repoRoot.resolve(".atropos/memory").toFile())
    }.getOrNull(),
    private val assets: LocalAssetGenerator = LocalAssetGenerator(repoRoot.resolve(".atropos/assets").toFile()),
    private val paidGate: EmergencyPaidGate = EmergencyPaidGate(),
    private val projectRegistry: ProjectRegistry = ProjectRegistry(repoRoot),
    private val projectSpecParser: AppProjectSpecParser = AppProjectSpecParser(),
    private val reader: DocumentReader = DocumentReader(repoRoot, FoundrySteps(ProviderReaderSeats(
        onboarding = ProviderOnboardingService()
    ))),
    private val planningGraph: InternalPlanningGraphService = InternalPlanningGraphService(
        repoRoot = repoRoot,
        executionDagSynthesizer = atropos.core.planning.InternalExecutionDagSynthesizer(
            atomContext = atropos.data.lakehouse.LakehouseAtomContextProvider()
        ),
        canonicalAtoms = SpecGraphCanonicalAtomProvider(
            repoRoot = repoRoot,
            atomizer = SpecGraphAtomizer { _, text -> reader.read(text) }
        )
    ),
    private val journal: EventJournalService = EventJournalService(repoRoot),
    private val liveRepairAction: FactoryLiveRepairAction = FactoryLiveRepairAction(repoRoot),
    private val orchestrator: AutonomousWaveOrchestrator = AutonomousWaveOrchestrator.createDefault(repoRoot),
    private val repairs: WaveModel = WaveModel { prompt, context -> ProviderWaveModel().ask(prompt, context) }
) {
    private val runtimeConfig: AtroposConfig = AtroposConfig.load()

    /**
     * Convert a prompt into a typed FactoryPlan.
     * No template generation, no scaffold emission.
     */
    fun plan(prompt: String): FactoryPlan {
        val clean = prompt.trim().ifBlank { "build local app" }
        val projectSpec = projectSpecParser.parse(clean)
        val intent = FactoryPlanHelper.classify(projectSpecParser, clean)
        val steps = FactoryPlanHelper.stepsFor(intent)
        return FactoryPlan(
            id = "factory-${FactoryLineage.sha256(clean).take(16)}",
            prompt = clean,
            intent = intent,
            projectSpec = projectSpec,
            steps = steps,
            paidAllowed = paidGate.status().active != null,
            queuedWork = emptyList(),
            assetFiles = emptyList(),
            memoryRecordId = null
        )
    }

    private val mutationGate = AppProjectMutationGate(repoRoot)
    private val hierarchyGate = FactoryHierarchyGate()
    private val delivery = FactoryDelivery(AppVerificationHelper(repoRoot, AppProjectMutationGate.localAgency(repoRoot)))
    private val completion = FactoryCompletion(
        deliver = delivery::deliver,
        hold = { request, project -> reader.complete(mapOf("the request" to request), project) },
        model = repairs
    )

    fun planWave(prompt: String, clarificationAnswers: List<Boolean> = emptyList()): WaveExecutionRequest {
        atropos.core.provider.ModelDiscoveryEngine.ensureDiscovered()
        val factoryPlan = plan(prompt)
        BundledSpecGraph.root()
        val lineage = FactoryLineageFactory.prepare(
            repoRoot,
            factoryPlan.id,
            factoryPlan.prompt,
            factoryPlan.projectSpec,
            runMemory = memory,
            clarificationAnswers = clarificationAnswers,
            localOnly = runtimeConfig.runtime.localOnly
        )

        val targetDir = repoRoot.resolve(".atropos/generated-projects")
            .resolve("${AppProjectGenerator.safeName(factoryPlan.projectSpec.intent.name)}-${factoryPlan.id}")

        return WaveExecutionRequest.fromFactoryPlan(factoryPlan, lineage, targetDir)
    }

    /** Writes, checks and commits the project. Whatever refuses along the way ends the run with its reason. */
    fun runLocal(prompt: String, clarificationAnswers: List<Boolean> = emptyList()): FactoryPlan {
        val request = planWave(prompt, clarificationAnswers)
        mutationGate.requireAllowed(repoRoot, request.targetDirectory)
        return underCommand(request) { orchestrator.execute(request) }
    }

    /** Carries a stopped run on from its last step, and checks and commits the project like a first run. */
    fun resumeWave(context: FactoryResumeContext): FactoryPlan {
        val saved = context.promptArtifact.parent
        val request = planWave(FactoryClarificationRequest.loadPrompt(saved), FactoryClarificationRequest.savedAnswers(saved))
        check(request.requestId == context.handoff.runId) {
            "the saved request belongs to run ${request.requestId}, not to ${context.handoff.runId}"
        }
        mutationGate.requireAllowed(repoRoot, request.targetDirectory)
        return underCommand(request) { orchestrator.resume(request, context.handoff.dagId, context.acceptanceFreeze) }
    }

    /** Hands the job down to a worker, and gives the territory back when the job ends, however it ends. */
    private fun underCommand(request: WaveExecutionRequest, run: () -> atropos.core.orchestration.WaveExecutionResult): FactoryPlan {
        val lease = runCatching {
            hierarchyGate.dispatch(
                projectId = request.requestId,
                territory = repoRoot.relativize(request.targetDirectory).joinToString("/"),
                sourceCoordinate = "AppFactoryRouter",
                capabilities = listOf("plan", "synthesize", "verify")
            )
        }.onFailure { atropos.core.thinking.Thinking.step("hierarchy", "no manager took this run on: ${it.message}") }.getOrNull()
        return try {
            deliver(request, run()).also { lease?.awaitAudit("the project passed its own check; no independent audit has run") }
        } catch (failure: Throwable) {
            lease?.fail(failure.message.orEmpty())
            throw failure
        }
    }

    private fun deliver(request: WaveExecutionRequest, result: atropos.core.orchestration.WaveExecutionResult): FactoryPlan {
        check(result.success) {
            "Wave execution failed: ${result.message}. " +
                "Completed: ${result.completedAtoms.joinToString(", ")}. " +
                "Failed: ${result.failedAtoms.joinToString(", ")}. " +
                "Blocked: ${result.blockedAtoms.joinToString(", ")}"
        }
        val finished = completion.finish(request, result)
        return plan(request.prompt).copy(
            id = request.requestId,
            generatedProject = finished.project,
            planningDagId = result.dagId,
            plannedAtomIds = result.completedAtoms,
            promptFingerprint = request.lineage.promptFingerprint,
            promptSha256 = request.lineage.promptSha256,
            promptSpans = request.lineage.promptSpans,
            terminationReason = "wave execution completed: ${result.completedAtoms.size} atoms passed the project's own check; " +
                "no independent audit has run; ${finished.note}"
        )
    }

    fun resume(runId: String): FactoryResumeContext {
        val context = FactoryRunHandoff.readContext(repoRoot, runId)
        val dag = DagStore(repoRoot).readDag(context.handoff.dagId)
        atropos.core.thinking.Thinking.step(
            "resume",
            "Resuming run '$runId': loaded DAG '${context.handoff.dagId}' (${dag?.nodes?.size ?: 0} nodes, ${context.handoff.openWork} open). " +
            "Hashing verified: freeze_sha256=${context.acceptanceFreeze.sha256} prompt_fingerprint=${context.promptFingerprint}"
        )
        atropos.core.thinking.Thinking.detail(
            "resume",
            "Restoring run '$runId' artifacts: prompt=${context.promptArtifact} requirements=${context.requirementsArtifact} plan=${context.planArtifact} freeze=${context.acceptanceFreezeArtifact}"
        )
        return context
    }

    fun resume(
        runId: String,
        freeze: FactoryAcceptanceFreeze,
        executeWave: (List<atropos.core.dag.DagNode>) -> Set<String>
    ): FactoryLoopResult {
        val handoff = FactoryRunHandoff.read(repoRoot, runId)
        val repairRouter = FactoryRepairRouter(repoRoot, DagStore(repoRoot), memory)
        val targetDir = resolveTargetDirectoryForRun(runId)
        return FactoryObligationLoop(DagStore(repoRoot)).resume(
            handoff = handoff,
            freeze = freeze,
            repairHandler = { dagId: String, failedNode: atropos.core.dag.DagNode, errorLog: String, attempt: Int ->
                repairRouter.repair(dagId, failedNode, errorLog, attempt, targetDir)
            },
            executeWave = executeWave
        )
    }

    private fun resolveTargetDirectoryForRun(runId: String): Path {
        val genDir = repoRoot.resolve(".atropos/generated-projects")
        if (java.nio.file.Files.isDirectory(genDir)) {
            val matched = genDir.toFile().listFiles()?.firstOrNull { it.isDirectory && it.name.endsWith("-$runId") }
            if (matched != null) return matched.toPath()
        }
        error("factory run '$runId' has no project under .atropos/generated-projects")
    }

    fun runClarified(projectId: String, answers: List<Boolean>): FactoryPlan {
        require(projectId.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,127}"))) {
            "factory project id is invalid"
        }
        val runRoot = repoRoot.resolve(".atropos/research/factory").resolve(projectId).normalize()
        require(runRoot.startsWith(repoRoot.toAbsolutePath().normalize())) {
            "factory clarification path escaped repository root"
        }
        val request = FactoryClarificationRequest.load(runRoot)
        val persistedAnswers = FactoryClarificationRequest.loadAnswers(runRoot, request)
        require(persistedAnswers == answers) { "factory clarification answers do not match persisted lineage" }
        val prompt = FactoryClarificationRequest.loadPrompt(runRoot)
        return runLocal(prompt, answers)
    }

    fun resumePlan(runId: String): FactoryPlan {
        require(runId.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,127}"))) {
            "factory project id is invalid"
        }
        val runRoot = repoRoot.resolve(".atropos/research/factory").resolve(runId).normalize()
        require(runRoot.startsWith(repoRoot.toAbsolutePath().normalize())) {
            "factory resume path escaped repository root"
        }
        val promptPath = runRoot.resolve("user-prompt.md")
        if (!java.nio.file.Files.isRegularFile(promptPath) || java.nio.file.Files.isSymbolicLink(promptPath)) {
            throw IllegalArgumentException(
                "no resumable factory run '$runId' under .atropos/research/factory (missing user-prompt.md); " +
                    "start one with /factory run <prompt>"
            )
        }
        val prompt = FactoryClarificationRequest.loadPrompt(runRoot)
        return runLocal(prompt, FactoryClarificationRequest.savedAnswers(runRoot))
    }

    private fun runLocalInternal(
        prompt: String,
        projectIdOverride: String? = null,
        clarificationAnswers: List<Boolean> = emptyList()
    ): FactoryPlan {
        val planned = plan(prompt)
        val base = projectIdOverride?.let { planned.copy(id = it) } ?: planned
        val lineage = FactoryLineageFactory.prepare(
            repoRoot,
            base.id,
            base.prompt,
            base.projectSpec,
            runMemory = memory,
            clarificationAnswers = clarificationAnswers,
            localOnly = runtimeConfig.runtime.localOnly
        )

        val orchestrator = FactoryRunOrchestrator(
            repoRoot = repoRoot,
            memory = memory,
            assets = assets,
            projectRegistry = projectRegistry,
            planningGraph = planningGraph,
            journal = journal,
            repairVerificationFailure = liveRepairAction::invoke
        )
        return orchestrator.orchestrateRun(base, lineage)
    }

    fun render(plan: FactoryPlan): String = FactoryPlanHelper.render(plan)

    fun isSourceTextFile(targetDir: Path, path: Path): Boolean {
        val rel = targetDir.relativize(path).toString().replace('\\', '/')
        val segments = rel.split('/')
        if (segments.any { it in IGNORED_DIRECTORY_SEGMENTS }) return false
        val ext = path.fileName.toString().substringAfterLast('.', "").lowercase()
        return ext !in BINARY_EXTENSIONS
    }

    companion object {
        val PYTHON_ENV: Map<String, String> = mapOf("PYTHONPATH" to ".")

        val IGNORED_DIRECTORY_SEGMENTS: Set<String> = setOf(
            ".atropos",
            ".git",
            "__pycache__",
            ".venv",
            "venv",
            "node_modules",
            "build",
            "dist",
            "target",
            ".gradle",
            ".idea"
        )

        val BINARY_EXTENSIONS: Set<String> = setOf(
            "pyc", "pyo", "pyd", "so", "dll", "dylib", "class", "jar", "war", "ear",
            "wal", "db", "sqlite", "sqlite3", "bin", "dat", "iso", "img",
            "png", "jpg", "jpeg", "gif", "ico", "bmp", "tiff", "webp",
            "pdf", "zip", "tar", "gz", "bz2", "xz", "7z", "zst"
        )
    }
}
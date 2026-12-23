/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.orchestration

import atropos.core.dag.DagDefinition
import atropos.core.dag.DagNode
import atropos.core.dag.DagNodeAction
import atropos.core.dag.DagNodeState
import atropos.core.factory.AppProjectGenerator
import atropos.core.factory.ProjectEntryFiles
import atropos.core.factory.ProjectLanguage
import atropos.core.factory.ProjectLanguageLayout
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant

/**
 * Plans the nodes of a wave and carries out what each node asks for. The Wave-0 contract lattice
 * itself belongs to [atropos.core.contract.ContractLatticeSynthesizer].
 *
 * It holds no source code of its own. What a file says comes from [model]; where files go and how
 * the project is checked comes from the layout of the detected [ProjectLanguage].
 */
class WaveNodeSynthesizer(
    private val model: WaveModel = ProviderWaveModel()
) {
    private val author = WaveFileAuthor(model)
    private val planner = WaveFilePlanner(model)

    fun synthesize(request: WaveExecutionRequest): DagDefinition = DagDefinition(
        id = "dag-${request.requestId}",
        label = "factory: ${request.projectSpec.intent.name}",
        projectId = request.lineage.projectId,
        nodes = buildNodesFromSpec(request),
        createdAt = Instant.now(),
        updatedAt = Instant.now(),
        metaFile = request.targetDirectory.resolve(".atropos/dag/dag.json")
    )

    fun synthesizeNode(node: DagNode, worktreeRoot: Path, request: WaveExecutionRequest): SynthesisResult {
        return when (node.action) {
            DagNodeAction.CREATE_FILE, DagNodeAction.EDIT_FILE -> {
                val path = node.actionPayload ?: return SynthesisResult(false, "no action payload for file synthesis")
                author.write(path, node.label, node.id, worktreeRoot, request)
            }
            DagNodeAction.PROVIDER_CALL -> synthesizeProviderCall(node)
            DagNodeAction.RUN_COMMAND, DagNodeAction.RUN_TEST, DagNodeAction.RUN_BUILD -> synthesizeCommand(node, worktreeRoot)
            DagNodeAction.VERIFY, DagNodeAction.COMPILE_GATE, DagNodeAction.SMOKE_GATE, DagNodeAction.ACCEPTANCE_GATE -> {
                layFoundation(worktreeRoot, request, replaceCheck = false)
                SynthesisResult(true, "verification gate in place")
            }
            else -> SynthesisResult(false, "unsupported action: ${node.action}")
        }
    }

    /**
     * Writes the manifests and verify.sh of the project's language where they are missing. With
     * [replaceCheck] the check is put back as it was planned, whatever happened to it since: no
     * author and no repair may decide how its own work is judged.
     */
    fun layFoundation(directory: Path, request: WaveExecutionRequest, replaceCheck: Boolean) {
        val language = ProjectLanguage.layoutFor(ProjectLanguage.detect(request.projectSpec.prompt))
        val packageName = AppProjectGenerator.safeName(request.projectSpec.intent.name)
        Files.createDirectories(directory)
        ProjectLanguageLayout.forLanguage(language).foundation(packageName).forEach { (path, text) ->
            val file = directory.resolve(path)
            if (Files.exists(file) && !(replaceCheck && path == CHECK)) return@forEach
            Files.writeString(file, text)
            if (path == CHECK) file.toFile().setExecutable(true)
        }
    }

    /**
     * The files the request is broken down into, and the check. A request of a single sentence is one
     * program and its tests. A language without a layout gets the check alone, which says so and
     * fails: a file in a guessed place would only cost quota.
     */
    private fun buildNodesFromSpec(request: WaveExecutionRequest): List<DagNode> {
        val language = ProjectLanguage.layoutFor(ProjectLanguage.detect(request.projectSpec.prompt))
        val files = ProjectEntryFiles.of(language, AppProjectGenerator.safeName(request.projectSpec.intent.name))
        val plan = files?.let { planFiles(request, language, it) } ?: WaveFilePlan()
        val names = plan.files.withIndex().associate { (index, file) ->
            file.path to when (file.path) {
                files?.main -> "main"
                files?.test -> "test"
                else -> "file${index + 1}"
            }
        }
        val written = plan.files.map { file ->
            val needs = file.needs.map { nodeId(names.getValue(it), request) }
            node(request, names.getValue(file.path), file.purpose, DagNodeAction.CREATE_FILE, file.path, needs)
        }
        return written + node(
            request, "verify", "Run the project's own check (${language.displayName})", DagNodeAction.VERIFY, "sh $CHECK", written.map { it.id }
        )
    }

    private fun planFiles(request: WaveExecutionRequest, language: ProjectLanguage, entry: ProjectEntryFiles): WaveFilePlan {
        val passages = RequestPassages.of(request.prompt)
        if (passages.size > 1) {
            return planner.plan(request, passages, language, entry).also { it.save(request.targetDirectory) }
        }
        val all = passages.map { it.number }.toSet()
        return WaveFilePlan(
            listOf(
                PlannedFile(entry.main, "The program itself (${language.displayName})", emptyList(), all),
                PlannedFile(entry.test, "Tests of what was asked for (${language.displayName})", listOf(entry.main), all)
            )
        )
    }

    private fun nodeId(name: String, request: WaveExecutionRequest) = "node-$name-${request.requestId}"

    private fun node(
        request: WaveExecutionRequest, name: String, label: String, action: DagNodeAction, payload: String, dependencies: List<String>
    ): DagNode {
        val written = if (action == DagNodeAction.CREATE_FILE) listOf(payload) else emptyList()
        return DagNode(
            id = nodeId(name, request),
            dagId = "dag-${request.requestId}",
            label = label,
            dependencies = dependencies,
            territory = written,
            action = action,
            actionPayload = payload,
            expectedOutputs = written,
            state = DagNodeState.PENDING,
            createdAt = Instant.now(),
            updatedAt = Instant.now(),
            metaFile = request.targetDirectory.resolve(".atropos/dag/nodes/$name.json")
        )
    }

    /** The answer is the step's outcome. Reporting only that a call was made would throw it away. */
    private fun synthesizeProviderCall(node: DagNode): SynthesisResult =
        when (val answer = model.ask(node.label, "Synthesizing node ${node.id}")) {
            is WaveAnswer.Unavailable -> SynthesisResult(false, answer.reason)
            is WaveAnswer.Text -> SynthesisResult(true, "provider ${answer.author} answered: ${answer.text.take(2_000)}")
        }

    private fun synthesizeCommand(node: DagNode, worktreeRoot: Path): SynthesisResult {
        val command = node.actionPayload ?: return SynthesisResult(false, "no command payload")
        val scriptPath = worktreeRoot.resolve(".atropos/scripts/${node.id}.sh")
        scriptPath.parent?.let { Files.createDirectories(it) }
        Files.writeString(scriptPath, "#!/usr/bin/env sh\nset -eu\n$command\n")
        return SynthesisResult(true, "command script written: ${worktreeRoot.relativize(scriptPath)}")
    }

    private companion object {
        const val CHECK = "verify.sh"
    }
}

data class SynthesisResult(val success: Boolean, val message: String)

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.factory

import atropos.core.dag.DagNode
import atropos.core.orchestration.RepairDialogue
import atropos.core.orchestration.WaveExecutionRequest
import atropos.core.orchestration.WaveExecutionResult
import atropos.core.orchestration.WaveModel
import atropos.core.specgraph.CompletionReport
import atropos.core.specgraph.DocumentNotRead
import atropos.core.thinking.Thinking
import java.nio.file.Files
import java.nio.file.Path

/** @param note what was found of the request, in one line for the operator. */
data class FinishedProject(val project: GeneratedAppProject, val note: String)

/**
 * Delivers a program and then holds it against the request it came from. A program that passes its
 * own check can still lack half of what was asked for, since the same model may have left it out of
 * both. What is missing is built and checked again as long as that brings the program closer; an
 * addition that breaks it or brings nothing is taken back. What stays missing is named.
 */
class FactoryCompletion(
    private val deliver: (WaveExecutionRequest, WaveExecutionResult) -> GeneratedAppProject,
    private val hold: (request: String, project: Path) -> CompletionReport,
    model: WaveModel
) {
    private val builder = RepairDialogue(model)

    fun finish(request: WaveExecutionRequest, result: WaveExecutionResult): FinishedProject {
        val folder = request.targetDirectory
        var project = deliver(request, result)
        var report = try {
            hold(request.prompt, folder)
        } catch (nobody: DocumentNotRead) {
            return FinishedProject(project, "not held against the request: ${nobody.message}")
        }
        while (report.open.isNotEmpty()) {
            Thinking.step("complete", report.summary)
            val before = GeneratedTree.files(folder).associateWith { Files.readAllBytes(folder.resolve(it)) }
            val better = add(request, result, report)
            if (better == null) {
                putBack(folder, before)
                project = deliver(request, result)
                break
            }
            project = better.first
            report = better.second
        }
        write(folder, report)
        return FinishedProject(project, "held against the request: ${report.summary}" + named(report))
    }

    /** The program with something added that was missing, or null when nothing came of it. */
    private fun add(request: WaveExecutionRequest, result: WaveExecutionResult, report: CompletionReport): Pair<GeneratedAppProject, CompletionReport>? {
        val step = DagNode(id = "complete-${request.requestId}", dagId = result.dagId, label = "holding the program against what was asked for")
        val outcome = builder.repair(request.targetDirectory, step, missing(report), request)
        outcome.problem?.let { problem ->
            Thinking.step("complete", "what is missing was not built: $problem")
            return null
        }
        return try {
            val project = deliver(request, result)
            val now = hold(request.prompt, request.targetDirectory)
            (project to now).takeIf { now.open.size < report.open.size }
        } catch (broken: IllegalStateException) {
            Thinking.step("complete", "the addition is taken back: ${broken.message}")
            null
        }
    }

    private fun missing(report: CompletionReport): String = buildString {
        appendLine("The program runs, but these parts of what was asked for are not in it as they should be. Add them.")
        report.open.forEach { demand ->
            appendLine("- ${demand.state}: ${demand.statement}")
            demand.sights.distinct().forEach { appendLine("  so far ${it.path}:${it.lines}  ${it.words}") }
            if (demand.why.isNotEmpty()) appendLine("  ${demand.why}")
        }
    }

    private fun putBack(folder: Path, before: Map<String, ByteArray>) {
        GeneratedTree.files(folder).filterNot(before::containsKey).forEach { Files.deleteIfExists(folder.resolve(it)) }
        before.forEach { (path, bytes) ->
            val file = folder.resolve(path)
            if (!Files.isRegularFile(file) || !Files.readAllBytes(file).contentEquals(bytes)) {
                Files.createDirectories(file.parent)
                Files.write(file, bytes)
            }
        }
    }

    private fun write(folder: Path, report: CompletionReport) {
        val evidence = folder.resolve(REPORT)
        Files.createDirectories(evidence.parent)
        AppFileHelper.writeAtomic(evidence, report.render() + "\n")
    }

    private fun named(report: CompletionReport): String =
        (report.open.map { "${it.state}: ${it.statement}" } + report.questions.map { "for you to decide: $it" })
            .joinToString("; ").let { if (it.isEmpty()) "" else ": $it" }

    companion object {
        /** What was asked for and where it stands, kept with the project. */
        const val REPORT = ".atropos/evidence/completion.txt"
    }
}

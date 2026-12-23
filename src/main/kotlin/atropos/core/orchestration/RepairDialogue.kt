/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.orchestration

import atropos.core.dag.DagNode
import atropos.core.factory.AppFileHelper
import atropos.core.factory.GeneratedTree
import atropos.core.thinking.Thinking
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption

/** @param author who answered last, or null when nobody did. */
data class RepairOutcome(val author: String?, val files: List<String>, val problem: String? = null)

/**
 * Has a model repair a project and applies only what could be checked. An answer that cannot be
 * used goes back with the reason; whoever cannot follow the form of the question is asked in
 * [RepairSteps] instead. A test is rewritten only after [TestReferee] ruled it wrong.
 */
class RepairDialogue(private val model: WaveModel) {
    private val referee = TestReferee(model)
    private val author = WaveFileAuthor(model)
    private val testFiles = TestFileCheck()

    fun repair(project: Path, step: DagNode, errorLog: String, request: WaveExecutionRequest?): RepairOutcome {
        rewriteBrokenTests(project, step, request)?.let { return it }
        val brief = RepairBrief.compose(project, step, errorLog, request)
        var problem = ""
        var last: String? = null
        var inSteps = false
        var silence = ""
        repeat(TRIES) {
            val sentBack = if (problem.isEmpty()) "" else "\nYour last answer could not be used: $problem\nAnswer again in full.\n"
            val listening = WaveModel { question, context ->
                model.ask(question, context).also {
                    when (it) {
                        is WaveAnswer.Text -> last = it.author
                        is WaveAnswer.Unavailable -> silence = it.reason
                    }
                }
            }
            val read = if (inSteps) RepairSteps(listening).ask(project, step.id, brief, sentBack) else
                when (val asked = listening.ask(brief.text + sentBack, "Repairing ${step.id}")) {
                    is WaveAnswer.Unavailable -> null
                    is WaveAnswer.Text -> RepairAnswer.read(asked.text, project, brief).also {
                        if (it is RepairAnswer.Unusable) record(project, REFUSED, "${it.reasons.joinToString("; ")}\n${asked.text.take(MAX_KEPT_CHARS)}\n")
                    }
                }
            problem = when (read) {
                null -> return RepairOutcome(last, emptyList(), silence)
                is RepairAnswer.Unusable -> {
                    inSteps = inSteps || !read.readable
                    read.reasons.joinToString("; ")
                }
                is RepairAnswer.Change -> {
                    read.files.forEach { (path, source) -> write(project.resolve(path), source) }
                    return RepairOutcome(last, read.files.keys.toList())
                }
                is RepairAnswer.Dispute -> {
                    val standing = read.claims.mapValues { (test, claim) -> settle(test, claim, project, step, request) }
                    val rewritten = standing.filterValues { it == null }.keys.toList()
                    if (rewritten.isNotEmpty()) return RepairOutcome(last, rewritten)
                    standing.values.joinToString("; ")
                }
            }
            Thinking.detail("repair", "answer sent back: $problem")
        }
        return RepairOutcome(last, emptyList(), "no usable repair after $TRIES answers: $problem")
    }

    /** A test that is broken by itself is proven wrong. Nobody has to notice it, claim it or judge it. */
    private fun rewriteBrokenTests(project: Path, step: DagNode, request: WaveExecutionRequest?): RepairOutcome? {
        if (request == null) return null
        val broken = GeneratedTree.files(project).filter(RepairBrief::isTest)
            .associateWith { testFiles.faults(project, it, Files.readString(project.resolve(it))) }.filterValues { it.isNotEmpty() }
        if (broken.isEmpty()) return null
        var last: String? = null
        val listening = WaveFileAuthor { question, context -> model.ask(question, context).also { if (it is WaveAnswer.Text) last = it.author } }
        broken.forEach { (test, faults) ->
            record(project, RULINGS, "BROKEN | $test | ${faults.joinToString("; ")}".replace('\n', ' '))
            val purpose = "Tests of what was asked for. The version below cannot stay as it is: ${faults.joinToString("; ")}. Keep whatever is not touched by that."
            val written = listening.write(test, purpose, step.id, project, request)
            if (!written.success) return RepairOutcome(last, emptyList(), written.message)
        }
        return RepairOutcome(last, broken.keys.toList())
    }

    /** Null when the test was ruled wrong and written again; otherwise why it stands. */
    private fun settle(test: String, claim: String, project: Path, step: DagNode, request: WaveExecutionRequest?): String? {
        if (request == null) return "the test stands, because the request is not known here"
        val ruling = referee.rule(request.prompt, test, Files.readString(project.resolve(test)), claim)
        record(project, RULINGS, "${if (ruling.wrong) "WRONG" else "STANDS"} | $test | claim: $claim | ruling: ${ruling.reason}".replace('\n', ' '))
        if (!ruling.wrong) return "the test stands ($test): ${ruling.reason}"
        val purpose = "Tests of what was asked for. The version below was ruled wrong. Said against it: $claim. " +
            "Ruling: ${ruling.reason}. Keep whatever is not touched by that."
        val written = author.write(test, purpose, step.id, project, request)
        return if (written.success) null else written.message
    }

    private fun record(project: Path, file: String, entry: String) {
        val evidence = project.resolve(file)
        Files.createDirectories(evidence.parent)
        Files.writeString(evidence, entry + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND)
    }

    private fun write(target: Path, source: String) {
        target.parent?.let { Files.createDirectories(it) }
        AppFileHelper.writeAtomic(target, source)
    }

    companion object {
        const val TRIES = 3

        /** Every disputed test with its ruling, kept with the project. */
        const val RULINGS = ".atropos/evidence/test-rulings.txt"

        /** Every answer that could not be used, with the reason. */
        const val REFUSED = ".atropos/evidence/refused-repairs.txt"
        private const val MAX_KEPT_CHARS = 4_000
    }
}

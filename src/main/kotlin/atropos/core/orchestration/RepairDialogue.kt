/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.orchestration

import atropos.core.dag.DagNode
import atropos.core.factory.AppFileHelper
import atropos.core.thinking.Thinking
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption

/** @param author who answered last, or null when nobody did. */
data class RepairOutcome(val author: String?, val files: List<String>, val problem: String? = null)

/**
 * Has a model repair a project and applies only what could be checked. An answer that cannot be
 * used goes back with the reason. A test is rewritten only after [TestReferee] ruled it wrong.
 */
class RepairDialogue(private val model: WaveModel) {
    private val referee = TestReferee(model)
    private val author = WaveFileAuthor(model)

    fun repair(project: Path, step: DagNode, errorLog: String, request: WaveExecutionRequest?): RepairOutcome {
        val brief = RepairBrief.compose(project, step, errorLog, request)
        var problem = ""
        var last: String? = null
        repeat(TRIES) {
            val sentBack = if (problem.isEmpty()) "" else "\nYour last answer could not be used: $problem\nAnswer again in full.\n"
            val answer = when (val asked = model.ask(brief.text + sentBack, "Repairing ${step.id}")) {
                is WaveAnswer.Unavailable -> return RepairOutcome(last, emptyList(), asked.reason)
                is WaveAnswer.Text -> asked
            }
            last = answer.author
            problem = when (val read = RepairAnswer.read(answer.text, project, brief)) {
                is RepairAnswer.Unusable -> read.reasons.joinToString("; ")
                is RepairAnswer.Change -> {
                    read.files.forEach { (path, source) -> write(project.resolve(path), source) }
                    return RepairOutcome(last, read.files.keys.toList())
                }
                is RepairAnswer.Dispute -> settle(read, project, step, request) ?: return RepairOutcome(last, listOf(read.test))
            }
            Thinking.detail("repair", "answer sent back: $problem")
        }
        return RepairOutcome(last, emptyList(), "no usable repair after $TRIES answers: $problem")
    }

    /** Null when the test was ruled wrong and written again; otherwise why it stands. */
    private fun settle(dispute: RepairAnswer.Dispute, project: Path, step: DagNode, request: WaveExecutionRequest?): String? {
        if (request == null) return "the test stands, because the request is not known here"
        val ruling = referee.rule(request.prompt, dispute.test, Files.readString(project.resolve(dispute.test)), dispute.claim)
        record(project, "${if (ruling.wrong) "WRONG" else "STANDS"} | ${dispute.test} | claim: ${dispute.claim} | ruling: ${ruling.reason}")
        if (!ruling.wrong) return "the test stands: ${ruling.reason}"
        val purpose = "Tests of what was asked for. The version below was ruled wrong, because of ${ruling.reason}. Keep whatever is not touched by that."
        val written = author.write(dispute.test, purpose, step.id, project, request)
        return if (written.success) null else written.message
    }

    private fun record(project: Path, line: String) {
        val rulings = project.resolve(RULINGS)
        Files.createDirectories(rulings.parent)
        Files.writeString(rulings, line.replace('\n', ' ') + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND)
    }

    private fun write(target: Path, source: String) {
        target.parent?.let { Files.createDirectories(it) }
        AppFileHelper.writeAtomic(target, source)
    }

    companion object {
        const val TRIES = 3

        /** Every disputed test with its ruling, kept with the project. */
        const val RULINGS = ".atropos/evidence/test-rulings.txt"
    }
}

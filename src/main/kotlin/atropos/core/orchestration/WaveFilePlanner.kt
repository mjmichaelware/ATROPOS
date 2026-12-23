/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.orchestration

import atropos.core.factory.AppProjectGenerator
import atropos.core.factory.ProjectEntryFiles
import atropos.core.factory.ProjectLanguage
import atropos.core.factory.ProjectLanguageLayout
import atropos.core.security.RedactionFilter
import atropos.core.thinking.Thinking

/**
 * Breaks a request down into the files that answer it. A model proposes, [WaveFilePlanCheck]
 * decides, and what was wrong goes back to the model. A document too long for one question is
 * planned part by part, each part seeing the files planned so far. A plan that is good except for
 * passages it twice left open is kept, and [WavePassagePlacer] finds the files for those.
 */
class WaveFilePlanner(private val model: WaveModel) {
    private val placer = WavePassagePlacer(model)

    fun plan(request: WaveExecutionRequest, passages: List<Passage>, language: ProjectLanguage, entry: ProjectEntryFiles): WaveFilePlan {
        val parts = parts(passages)
        return parts.foldIndexed(WaveFilePlan()) { index, planned, part ->
            Thinking.step("plan", "planning passages ${part.first().number}-${part.last().number} of ${passages.size}")
            planPart(planned, part, request, language, entry, last = index == parts.lastIndex)
        }
    }

    private fun planPart(
        planned: WaveFilePlan, part: List<Passage>, request: WaveExecutionRequest,
        language: ProjectLanguage, entry: ProjectEntryFiles, last: Boolean
    ): WaveFilePlan {
        var objections = emptyList<String>()
        var previous = ""
        repeat(TRIES) { attempt ->
            val question = question(planned, part, request, language, entry, last) + correction(previous, objections)
            val answer = when (val asked = model.ask(question, "Planning the files of ${request.projectSpec.intent.name}")) {
                is WaveAnswer.Unavailable -> error("the request was not planned: ${asked.reason}")
                is WaveAnswer.Text -> asked.text
            }
            val candidate = planned + WaveFilePlan.parse(answer)
            val expected = part.map { it.number }.toSet()
            objections = WaveFilePlanCheck.problems(candidate, expected, entry.takeIf { last })
            if (objections.isEmpty()) return candidate
            if (attempt > 0) placer.place(candidate, part)?.let { placed ->
                if (WaveFilePlanCheck.problems(placed, expected, entry.takeIf { last }).isEmpty()) return placed
            }
            Thinking.detail("plan", "plan sent back: ${objections.joinToString("; ")}\n${answer.take(MAX_SHOWN_CHARS)}")
            previous = answer
        }
        error("the request was not planned; after $TRIES tries: ${objections.joinToString("; ")}")
    }

    private fun question(
        planned: WaveFilePlan, part: List<Passage>, request: WaveExecutionRequest,
        language: ProjectLanguage, entry: ProjectEntryFiles, last: Boolean
    ): String = buildString {
        val redaction = RedactionFilter()
        val packageName = AppProjectGenerator.safeName(request.projectSpec.intent.name)
        appendLine("Plan the files of a program in ${language.displayName}. Each file is written later by someone who sees its purpose and the passages you name for it.")
        appendLine()
        appendLine("Answer only with lines of these two forms:")
        WaveFilePlan.FORMS.forEach { appendLine(it) }
        appendLine()
        appendLine("Rules:")
        appendLine("- Every passage below is named in at least one line. Read its meaning, not its words: a wish told as a story counts.")
        appendLine("- One responsibility per file. Files never need each other in a circle.")
        appendLine("- The program starts in ${entry.main} and its tests in ${entry.test}. Everything the passages ask for is tested.")
        if (!last) appendLine("- More passages follow later. Plan only what these ask for; you can add to a file by naming it again.")
        appendLine("- No '|' inside a purpose or a reason. verify.sh is not yours to plan; it runs:")
        appendLine(ProjectLanguageLayout.forLanguage(language).foundation(packageName).getValue("verify.sh").trimEnd())
        if (planned.files.isNotEmpty()) {
            appendLine()
            appendLine("=== Files planned so far ===")
            append(planned.copy(nothingToBuild = emptyMap()).render())
        }
        appendLine()
        appendLine("=== Passages ===")
        part.forEach { appendLine(redaction.redact(it.toString())) }
    }

    private fun correction(previous: String, objections: List<String>): String =
        if (objections.isEmpty()) "" else buildString {
            appendLine()
            appendLine("=== Your last answer ===")
            appendLine(previous.trim())
            appendLine("=== What is wrong with it ===")
            objections.forEach { appendLine("- $it") }
            appendLine("Answer again in full.")
        }

    private fun parts(passages: List<Passage>): List<List<Passage>> {
        val parts = mutableListOf(mutableListOf<Passage>())
        var length = 0
        passages.forEach { passage ->
            if (length + passage.text.length > PART_CHARS && parts.last().isNotEmpty()) {
                parts.add(mutableListOf())
                length = 0
            }
            parts.last().add(passage)
            length += passage.text.length
        }
        return parts
    }

    companion object {
        const val TRIES = 3

        /** How much of a request one question carries, so that a small free model can still answer it. */
        const val PART_CHARS = 12_000
        private const val MAX_SHOWN_CHARS = 2_000
    }
}

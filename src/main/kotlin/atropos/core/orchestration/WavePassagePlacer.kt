/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.orchestration

import atropos.core.security.RedactionFilter
import atropos.core.thinking.Thinking

/**
 * Finds the files for passages that a plan left open, in a question about nothing else. A passage
 * that still has no place afterwards goes to every file: then each author reads it, and it is not lost.
 */
class WavePassagePlacer(private val model: WaveModel) {
    /** Null when [plan] leaves no passage of [part] open, or has no file that could take one. */
    fun place(plan: WaveFilePlan, part: List<Passage>): WaveFilePlan? {
        val open = WaveFilePlanCheck.open(plan, part.map { it.number }.toSet())
        if (open.isEmpty() || plan.files.isEmpty()) return null
        val answer = model.ask(question(plan, part.filter { it.number in open }), "Finding files for passages ${open.joinToString()}")
        val lines = LINE.findAll((answer as? WaveAnswer.Text)?.text.orEmpty())
            .map { Triple(it.groupValues[1].toIntOrNull(), it.groupValues[2].split(',').map { path -> path.trim(' ', '`') }, it.groupValues[3].trim()) }
            .filter { it.first in open }.toList()

        val reasons = lines.filter { it.second.singleOrNull().equals("none", ignoreCase = true) }.associate { it.first!! to it.third }
        val files = plan.files.map { file ->
            val own = lines.filter { file.path in it.second }.mapNotNull { it.first }
            file.copy(passages = (file.passages + own).toSortedSet())
        }
        val placed = plan.copy(files = files, nothingToBuild = plan.nothingToBuild - open + reasons)
        val left = WaveFilePlanCheck.open(placed, open)
        if (left.isEmpty()) return placed
        Thinking.detail("plan", "passages ${left.joinToString()} go to every file")
        return placed.copy(files = files.map { it.copy(passages = (it.passages + left).toSortedSet()) }, nothingToBuild = placed.nothingToBuild - left)
    }

    private fun question(plan: WaveFilePlan, open: List<Passage>): String = buildString {
        val redaction = RedactionFilter()
        appendLine("A program is made of these files:")
        plan.files.forEach { appendLine("${it.path}: ${it.purpose}") }
        appendLine()
        appendLine("Nobody has said yet which of them have to do what these passages of the request say:")
        open.forEach { appendLine(redaction.redact(it.toString())) }
        appendLine()
        appendLine("Answer with one line for each passage and nothing else:")
        appendLine("passage number | paths of the files | what they have to do because of it")
        appendLine("If a passage asks nothing of the program at all, write 'none' for the paths and say what the passage is instead.")
    }

    private companion object {
        val LINE = Regex("""(?m)^\W*(\d+)\W*?\| *([^|\n]+?) *\| *(\S.*)$""")
    }
}

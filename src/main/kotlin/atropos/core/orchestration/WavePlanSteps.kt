/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.orchestration

import atropos.core.factory.ProjectEntryFiles
import atropos.core.factory.ProjectLanguage
import atropos.core.security.RedactionFilter

/**
 * Plans in small questions, for an author that cannot hold to the form of a whole plan. Where the
 * program and its tests start is known. Asked is which other files there are, in the order they are
 * written, and then, by [WavePassagePlacer], which of them answers which passage.
 */
class WavePlanSteps(private val model: WaveModel, private val placer: WavePassagePlacer) {
    /** [planned] and what [part] adds to it. Null when the answer names no file and does not say that none is needed. */
    fun plan(planned: WaveFilePlan, part: List<Passage>, language: ProjectLanguage, entry: ProjectEntryFiles): WaveFilePlan? {
        val named = read(model.planningAnswer(question(planned, part, language, entry), "Finding the files of the program")) ?: return null
        val known = planned.files.map { it.path }
        val before = known.filterNot { it == entry.main || it == entry.test }.toMutableList()
        val added = named.filterKeys { it != entry.main && it != entry.test && it !in known }.map { (path, purpose) ->
            PlannedFile(path, purpose, before.toList(), emptySet()).also { before += path }
        }
        val all = part.map { it.number }.toSet()
        val start = PlannedFile(
            entry.main, named[entry.main] ?: "The program itself (${language.displayName})", before.toList(), if (before.isEmpty()) all else emptySet()
        )
        val whole = planned + WaveFilePlan(added + start)
        // Tests answer for everything, so they would hide a passage that no other file takes up.
        val program = whole.copy(files = whole.files.filterNot { it.path == entry.test })
        val placed = placer.place(program, part) ?: program
        val tests = PlannedFile(
            entry.test, "Tests of what was asked for (${language.displayName})", before + entry.main, all - placed.nothingToBuild.keys
        )
        return placed + WaveFilePlan(planned.files.filter { it.path == entry.test } + tests)
    }

    private fun question(planned: WaveFilePlan, part: List<Passage>, language: ProjectLanguage, entry: ProjectEntryFiles): String = buildString {
        val redaction = RedactionFilter()
        appendLine("A program in ${language.displayName} has to do this:")
        part.forEach { appendLine(redaction.redact(it.toString())) }
        appendLine()
        appendLine("It starts in ${entry.main}, and its tests are in ${entry.test}.")
        planned.files.filterNot { it.path == entry.main || it.path == entry.test }.forEach { appendLine("It also has ${it.path}: ${it.purpose}") }
        appendLine("Which other files does it need? A small program needs none.")
        appendLine()
        appendLine("Answer with the single word none, or with one line for each other file and nothing else:")
        appendLine("path | what the file does")
        appendLine("Put a file below the ones it uses.")
    }

    companion object {
        private val LINE = Regex("""^(?:FILE *\| *)?([^\s|:]+) *([|:]) *([^|]*[^|\s]).*$""")

        /** Paths and purposes in the order they were given. */
        internal fun read(answer: String): Map<String, String>? {
            val lines = answer.lines().map { it.trim().trimStart('-', '*', ' ').replace("`", "") }
            val files = lines.mapNotNull(LINE::matchEntire)
                .filter { it.groupValues[2] == "|" || '.' in it.groupValues[1] }
                .filterNot { it.groupValues[1] == "path" || it.groupValues[1].equals("none", ignoreCase = true) }
                .associate { it.groupValues[1] to it.groupValues[3] }
            val none = lines.any { it.trim(' ', '.', '"', '\'').equals("none", ignoreCase = true) }
            return files.takeIf { it.isNotEmpty() || none }
        }
    }
}

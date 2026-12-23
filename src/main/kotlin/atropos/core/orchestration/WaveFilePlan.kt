/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.orchestration

import atropos.core.factory.AppFileHelper
import java.nio.file.Files
import java.nio.file.Path

/** One file of a program: why it exists, what has to be written before it, and which passages asked for it. */
data class PlannedFile(val path: String, val purpose: String, val needs: List<String>, val passages: Set<Int>)

/**
 * Which file answers which passage of a request. Written down as plain lines, so that a person can
 * read it and a model can answer in it:
 *
 *     FILE | path | purpose | needs: path, path | for: 1-4, 9
 *     NONE | 5, 6 | why these passages ask for nothing to be built
 */
data class WaveFilePlan(
    val files: List<PlannedFile> = emptyList(),
    val nothingToBuild: Map<Int, String> = emptyMap(),
    /** Lines that look like part of the plan and cannot be read. */
    val unreadable: List<String> = emptyList()
) {
    /** A file named in both plans is one file that answers to more passages. */
    operator fun plus(other: WaveFilePlan): WaveFilePlan {
        val merged = (files + other.files).groupBy { it.path }.values.map { same ->
            PlannedFile(
                path = same.first().path,
                purpose = same.map { it.purpose }.distinct().joinToString("; "),
                needs = same.flatMap { it.needs }.distinct(),
                passages = same.flatMap { it.passages }.toSortedSet()
            )
        }
        return WaveFilePlan(merged, nothingToBuild + other.nothingToBuild, unreadable + other.unreadable)
    }

    fun render(): String = buildString {
        files.forEach { appendLine("FILE | ${it.path} | ${it.purpose} | needs: ${it.needs.joinToString(", ")} | for: ${numbers(it.passages)}") }
        nothingToBuild.entries.groupBy({ it.value }, { it.key }).forEach { (reason, passages) ->
            appendLine("NONE | ${numbers(passages.toSet())} | $reason")
        }
    }

    fun save(project: Path) {
        val target = project.resolve(STORED_AT)
        Files.createDirectories(target.parent)
        AppFileHelper.writeAtomic(target, render())
    }

    companion object {
        private const val STORED_AT = ".atropos/plan/files.txt"

        /** What stands in the pattern of a NONE line. Whoever answers with it has given no reason. */
        const val REASON = "why they ask for nothing to be built"

        /** The two forms as an author is shown them. Repeated as a heading, they are no part of a plan. */
        val FORMS = listOf(
            "FILE | path | purpose, precise enough to write the file from | needs: paths that must be written first | for: passage numbers",
            "NONE | passage numbers | $REASON"
        )

        /** Null when the project was not planned file by file. */
        fun load(project: Path): WaveFilePlan? =
            project.resolve(STORED_AT).takeIf { Files.isRegularFile(it) }?.let { parse(Files.readString(it)) }

        fun parse(text: String): WaveFilePlan {
            var plan = WaveFilePlan()
            text.lines().map { it.trim().trimStart('-', '*', ' ').trim('`') }
                .filter { (it.startsWith("FILE") || it.startsWith("NONE")) && it !in FORMS }
                .forEach { line -> plan += readLine(line.split('|').map(String::trim)) ?: WaveFilePlan(unreadable = listOf(line)) }
            return plan
        }

        /** Lines in columns that belong to no form, so that their author can be told. */
        fun strayLines(text: String): List<String> = text.lines().map { it.trim().trimStart('-', '*', ' ', '`') }
            .filter { it.count { sign -> sign == '|' } > 1 && !it.startsWith("FILE") && !it.startsWith("NONE") }

        private fun readLine(cells: List<String>): WaveFilePlan? = when {
            cells[0] == "FILE" -> file(cells)
            cells.size in 2..3 && cells[0] == "NONE" -> passages(cells[1])?.let { passages ->
                WaveFilePlan(nothingToBuild = passages.associateWith { cells.getOrElse(2) { "" } })
            }
            else -> null
        }

        /** A file that needs nothing may leave that part out, as long as the passages are still marked as such. */
        private fun file(cells: List<String>): WaveFilePlan? {
            if (cells.size != 5 && !(cells.size == 4 && cells[3].startsWith("for:"))) return null
            val passages = passages(cells.last().removePrefix("for:")) ?: return null
            val needs = cells.getOrNull(3).takeIf { cells.size == 5 }.orEmpty().removePrefix("needs:").trim(' ', '[', ']').split(',')
                .map(String::trim).filter { it.isNotEmpty() && it != "-" && it.lowercase() != "none" }
            return WaveFilePlan(files = listOf(PlannedFile(cells[1].trim('`'), cells[2], needs.map { it.trim('`') }, passages)))
        }

        /** "1-4, 9" or "[1-4, 9]" as numbers. Null when any part of it is not a number or a range. */
        private fun passages(text: String): Set<Int>? {
            val parts = text.trim(' ', '[', ']').split(',').map(String::trim).filter(String::isNotEmpty)
            val ranges = parts.map { part ->
                val ends = part.split('-').map { it.trim(' ', '[', ']').toIntOrNull() ?: return null }
                if (ends.size > 2) return null
                ends.first()..ends.last()
            }
            return ranges.flatten().toSortedSet()
        }

        private fun numbers(passages: Set<Int>): String {
            val ranges = mutableListOf<IntRange>()
            passages.sorted().forEach { number ->
                val last = ranges.lastOrNull()
                if (last != null && number == last.last + 1) ranges[ranges.lastIndex] = last.first..number else ranges += number..number
            }
            return ranges.joinToString(", ") { if (it.first == it.last) "${it.first}" else "${it.first}-${it.last}" }
        }
    }
}

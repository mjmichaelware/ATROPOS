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

        /** Null when the project was not planned file by file. */
        fun load(project: Path): WaveFilePlan? =
            project.resolve(STORED_AT).takeIf { Files.isRegularFile(it) }?.let { parse(Files.readString(it)) }

        fun parse(text: String): WaveFilePlan {
            var plan = WaveFilePlan()
            text.lines().map { it.trim().trimStart('-', '*', ' ').trim('`') }.filter { it.startsWith("FILE") || it.startsWith("NONE") }.forEach { line ->
                plan += readLine(line.split('|').map(String::trim)) ?: WaveFilePlan(unreadable = listOf(line))
            }
            return plan
        }

        private fun readLine(cells: List<String>): WaveFilePlan? = when {
            cells.size == 5 && cells[0] == "FILE" -> passages(cells[4].removePrefix("for:"))?.let { passages ->
                val needs = cells[3].removePrefix("needs:").split(',').map(String::trim)
                    .filter { it.isNotEmpty() && it != "-" && it.lowercase() != "none" }
                WaveFilePlan(files = listOf(PlannedFile(cells[1], cells[2], needs, passages)))
            }
            cells.size == 3 && cells[0] == "NONE" && cells[2].isNotEmpty() -> passages(cells[1])?.let { passages ->
                WaveFilePlan(nothingToBuild = passages.associateWith { cells[2] })
            }
            else -> null
        }

        /** "1-4, 9" as numbers. Null when any part of it is not a number or a range. */
        private fun passages(text: String): Set<Int>? {
            val parts = text.split(',').map(String::trim).filter(String::isNotEmpty)
            val ranges = parts.map { part ->
                val ends = part.split('-').map { it.trim().toIntOrNull() ?: return null }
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

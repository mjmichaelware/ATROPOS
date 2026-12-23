/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.orchestration

import atropos.core.dag.DagNode
import atropos.core.factory.GeneratedTree
import atropos.core.security.RedactionFilter
import java.nio.file.Files
import java.nio.file.Path

/**
 * What a repairing model is told. Files are shown whole or as a marked part, never silently cut:
 * whoever sends back "the complete file" from half of one deletes the other half.
 *
 * @param facts what the check said, what was asked for and the files, without any question.
 * @param files every file a repair may name.
 * @param whole the files that are shown from the first line to the last.
 */
class RepairBrief private constructor(val facts: String, val files: List<String>, val whole: Set<String>) {
    /** The facts with the question that a single answer can settle. */
    val text: String = facts + "\n" + RULES

    companion object {
        private const val MAX_LOG_CHARS = 6_000
        private const val MAX_FILE_CHARS = 40_000
        private const val LINES_AROUND = 40
        private val TEST_FILE = Regex("""(^|/)(tests?/.+|test_[^/]+|[^/]+(_test|\.test|\.spec|Tests?)\.[a-z]+)$""")

        fun isTest(path: String): Boolean = TEST_FILE.containsMatchIn(path)

        fun compose(project: Path, step: DagNode, errorLog: String, request: WaveExecutionRequest?): RepairBrief {
            val whole = mutableSetOf<String>()
            val redaction = RedactionFilter()
            // The end of a tool's output names the error.
            val log = redaction.redact(errorLog).takeLast(MAX_LOG_CHARS)
            val files = GeneratedTree.files(project).filter { it != "verify.sh" }
                .sortedBy { file -> log.indexOf(file.substringAfterLast('/')).let { if (it < 0) Int.MAX_VALUE else it } }
            val facts = buildString {
                appendLine("A program does not pass its own check. Repair it.")
                appendLine("failed step: ${step.label}")
                section("What the check said", log)
                request?.let { section("What was asked for", redaction.redact(asked(it, files))) }
                var room = MAX_FILE_CHARS
                files.forEach { file ->
                    val source = runCatching { Files.readString(project.resolve(file)) }.getOrNull() ?: return@forEach
                    val part = if (source.length <= room) source else around(source, file, log)?.takeIf { it.length <= room }
                    if (part == source) whole += file
                    part?.let { room -= it.length }
                    section(if (part == source) file else "$file (only a part of it)", part ?: "(not shown)")
                }
            }
            return RepairBrief(facts, files, whole)
        }

        /** The whole request, or of a long one the passages that the files in the log answer. */
        private fun asked(request: WaveExecutionRequest, nearestFirst: List<String>): String {
            val plan = WaveFilePlan.load(request.targetDirectory)
            if (plan == null || request.prompt.length <= WaveFilePlanner.PART_CHARS) return request.prompt
            val order = plan.files.sortedBy { file -> nearestFirst.indexOf(file.path).let { if (it < 0) Int.MAX_VALUE else it } }
            val passages = RequestPassages.of(request.prompt).associateBy { it.number }
            val chosen = sortedMapOf<Int, Passage>()
            var room = WaveFilePlanner.PART_CHARS
            order.flatMap { it.passages }.distinct().mapNotNull(passages::get).forEach { passage ->
                room -= passage.text.length
                if (room >= 0) chosen[passage.number] = passage
            }
            return chosen.values.joinToString("\n")
        }

        private fun around(source: String, file: String, log: String): String? {
            val name = Regex.escape(file.substringAfterLast('/'))
            val line = Regex("$name\\D{1,12}(\\d+)").find(log)?.groupValues?.get(1)?.toIntOrNull() ?: return null
            return source.lines().drop((line - LINES_AROUND).coerceAtLeast(0)).take(2 * LINES_AROUND).joinToString("\n")
        }

        private fun StringBuilder.section(title: String, body: String) {
            appendLine()
            appendLine("=== $title ===")
            appendLine(body.trimEnd())
        }

        private val RULES = """
            |Rules:
            |- Change as little as possible, and make the program do what was asked. Never make it only look right to the check.
            |- One block for each change. The text between <<<< and ==== is copied exactly from the file and occurs there once:
            |--- EDIT: path ---
            |<<<<
            |lines as they are now
            |====
            |lines as they should be
            |>>>>
            |- A file that does not exist yet is sent whole:
            |--- FILE: path ---
            |its contents
            |--- END FILE ---
            |- Do not change a test. If a test demands something that was not asked for, or is not valid code itself, answer only with this line:
            |TEST WRONG | path of the test | what it demands and what was asked instead
            |""".trimMargin()
    }
}

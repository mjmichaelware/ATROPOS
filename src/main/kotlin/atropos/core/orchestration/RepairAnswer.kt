/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.orchestration

import atropos.core.provider.AdversarialResponseNormalizer
import java.nio.file.Files
import java.nio.file.Path

/** What a model sent back: the files as they would be, claims that tests are wrong, or what is wrong with the answer. */
sealed interface RepairAnswer {
    data class Change(val files: Map<String, String>) : RepairAnswer

    /** @param claims for each disputed test what is said against it. */
    data class Dispute(val claims: Map<String, String>) : RepairAnswer

    /** @param readable false when nothing in the answer had the form that was asked for. */
    data class Unusable(val reasons: List<String>, val readable: Boolean = true) : RepairAnswer

    companion object {
        private val EDIT = Regex("""--- EDIT: *(\S+) *---\r?\n<<<<\r?\n([\s\S]*?)\r?\n====\r?\n([\s\S]*?)^>>>>""", RegexOption.MULTILINE)
        private val DISPUTE = Regex("""(?m)^TEST WRONG \| *([^|\n]+?) *\| *(\S.*)$""")

        fun read(
            text: String, project: Path, brief: RepairBrief,
            normalizer: AdversarialResponseNormalizer = AdversarialResponseNormalizer()
        ): RepairAnswer {
            val claims = DISPUTE.findAll(text).associate { it.groupValues[1] to it.groupValues[2].trim() }
            if (claims.isNotEmpty()) {
                val unknown = claims.keys.filterNot { RepairBrief.isTest(it) && it in brief.files }
                return if (unknown.isEmpty()) Dispute(claims) else Unusable(unknown.map { "'$it' is not a test of this project" })
            }
            val reasons = mutableListOf<String>()
            val files = linkedMapOf<String, String>()
            EDIT.findAll(text).forEach { edit ->
                val (path, find, replacement) = edit.destructured
                val now = files[path] ?: read(project, path)
                val times = now?.let { occurrences(it, find) } ?: 0
                when {
                    now == null -> reasons += "'$path' cannot be edited, because it does not exist"
                    times != 1 -> reasons += "the text to change occurs $times times in '$path', not once"
                    else -> files[path] = now.replace(find, replacement.removeSuffix("\n").removeSuffix("\r"))
                }
            }
            normalizer.extractAndNormalize(EDIT.replace(text, "")).files.forEach { sent ->
                val replacesUnseen = read(project, sent.relativePath) != null && sent.relativePath !in brief.whole
                if (replacesUnseen) reasons += "'${sent.relativePath}' was not shown whole, so it can only be edited"
                else files[sent.relativePath] = sent.content + "\n"
            }
            if (files.isEmpty() && reasons.isEmpty()) {
                return Unusable(listOf("it contains no change in the form that was asked for"), readable = false)
            }
            return checked(files, reasons, project, normalizer)
        }

        /** [files] as a change, unless one of them may not be written, is broken, or none differs from what is there. */
        fun checked(
            files: Map<String, String>, before: List<String>, project: Path,
            normalizer: AdversarialResponseNormalizer = AdversarialResponseNormalizer()
        ): RepairAnswer {
            val reasons = before.toMutableList()
            files.forEach { (path, source) ->
                when {
                    !WaveFilePlanCheck.isProjectPath(path) -> reasons += "'$path' is not a file you may write"
                    RepairBrief.isTest(path) -> reasons += "'$path' is a test, and a repair does not change tests"
                    else -> reasons += normalizer.validateSyntax(path, source).violations.map { "$path: $it" }
                }
            }
            return when {
                reasons.isNotEmpty() -> Unusable(reasons)
                files.all { (path, source) -> read(project, path) == source } -> Unusable(listOf("it changes nothing"))
                else -> Change(files)
            }
        }

        private fun read(project: Path, path: String): String? =
            runCatching { project.resolve(path) }.getOrNull()?.takeIf { Files.isRegularFile(it) }?.let { Files.readString(it) }

        private fun occurrences(text: String, part: String): Int =
            if (part.isBlank()) 0 else generateSequence(text.indexOf(part)) { text.indexOf(part, it + 1) }.takeWhile { it >= 0 }.count()
    }
}

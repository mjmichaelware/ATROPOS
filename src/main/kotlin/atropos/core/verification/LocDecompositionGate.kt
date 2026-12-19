/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.verification

import java.io.File
import java.nio.file.Files
import java.nio.file.Path

data class FileLocViolation(
    val filePath: String,
    val observedLoc: Int,
    val maxAllowedLoc: Int
)

/** SD12-AF-01: what the file-size law says about one file in one change. */
enum class LocVerdict { WITHIN, SOFT_WARNING, LEGACY_WARNING, HARD_FAILURE }

data class LocJudgement(val path: String, val lines: Int, val before: Int?, val verdict: LocVerdict, val message: String)

/**
 * ATOM-LOC-008 and SD12-AF-01: 350 lines is the soft cap (warning), 500 the hard cap
 * (failure). Ratchet, identical to scripts/ci/anti_fake/loc_limits.py: a file fails when it is
 * new and over 500, crosses 500, or is already over 500 and grows. A legacy file over 500 that
 * did not grow only warns, so it never blocks unrelated work.
 */
class LocDecompositionGate(
    private val maxLoc: Int = HARD_CAP,
    private val softLoc: Int = SOFT_CAP
) {
    fun judge(path: String, after: Int, before: Int?): LocJudgement {
        val verdict = when {
            after <= softLoc -> LocVerdict.WITHIN
            after > maxLoc && (before == null || before <= maxLoc || after > before) -> LocVerdict.HARD_FAILURE
            after > maxLoc -> LocVerdict.LEGACY_WARNING
            else -> LocVerdict.SOFT_WARNING
        }
        val message = when (verdict) {
            LocVerdict.WITHIN -> "$after lines"
            LocVerdict.HARD_FAILURE -> "$after lines exceeds the $maxLoc-line hard cap; split it into decoupled files"
            LocVerdict.LEGACY_WARNING -> "legacy file at $after lines is over the $maxLoc-line hard cap; split it when you next work here"
            LocVerdict.SOFT_WARNING -> "$after lines exceeds the $softLoc-line soft cap; plan a split before $maxLoc"
        }
        return LocJudgement(path, after, before, verdict, message)
    }

    /** Judges working-tree [paths] against their size at [revision] (absent there means new). */
    fun judgeAgainstRevision(repoRoot: Path, paths: List<String>, revision: String = "HEAD"): List<LocJudgement> =
        paths.filter { it.substringAfterLast('.') in CODE }.mapNotNull { rel ->
            val file = repoRoot.resolve(rel)
            if (!Files.isRegularFile(file)) return@mapNotNull null
            judge(rel, countPhysicalLines(file.toFile()), linesAt(repoRoot, revision, rel))
        }

    /** Every production source file judged against [revision]; only ratchet breaches are failures. */
    fun checkDirectoryRatchet(repoRoot: Path, sourceRoot: String = "src/main/kotlin", revision: String = "HEAD"): List<LocJudgement> {
        val root = repoRoot.resolve(sourceRoot).toFile()
        if (!root.isDirectory) return emptyList()
        val paths = root.walkTopDown().filter { it.isFile && it.extension in CODE }
            .map { repoRoot.relativize(it.toPath()).toString().replace('\\', '/') }.toList()
        return judgeAgainstRevision(repoRoot, paths, revision).filter { it.verdict != LocVerdict.WITHIN }
    }

    /** Absolute ceiling with no ratchet: every file over the hard cap. */
    fun checkDirectory(sourceRoot: File): List<FileLocViolation> {
        if (!sourceRoot.exists() || !sourceRoot.isDirectory) return emptyList()
        return sourceRoot.walkTopDown()
            .filter { it.isFile && it.extension in CODE }
            .mapNotNull { file ->
                val lines = countPhysicalLines(file)
                if (lines > maxLoc) FileLocViolation(file.absolutePath, lines, maxLoc) else null
            }.toList()
    }

    private fun linesAt(repoRoot: Path, revision: String, rel: String): Int? = runCatching {
        val process = ProcessBuilder("git", "show", "$revision:$rel").directory(repoRoot.toFile()).redirectErrorStream(false).start()
        val text = process.inputStream.bufferedReader().readText()
        process.errorStream.readBytes()
        if (process.waitFor() != 0) null else text.count { it == '\n' }
    }.getOrNull()

    /** Newline count, the same measure loc_limits.py uses, so engine and CI agree on every file. */
    private fun countPhysicalLines(file: File): Int = file.readText().count { it == '\n' }

    companion object {
        const val SOFT_CAP = 350
        const val HARD_CAP = 500
        private val CODE = setOf("kt", "kts", "java", "ts", "tsx", "py")
    }
}

// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.auditor.range

import atropos.core.policy.BoundedProcessRunner
import java.nio.file.Path

/** One file changed in the range: git's status letter and its path at head. Deletions are excluded. */
data class ChangedFile(val status: Char, val path: String)

/**
 * SD12-AF-08. The commit range under audit, read exactly as the CI gate reads it
 * (scripts/ci/anti_fake/diff_range.py), so the engine and CI judge the same evidence.
 */
class RangeDiff(
    val repoRoot: Path,
    val base: String,
    val head: String,
    private val runner: BoundedProcessRunner = BoundedProcessRunner()
) {
    val files: List<ChangedFile> by lazy {
        git("diff", "--name-status", "-M", base, head).orEmpty().lines().filter { it.isNotBlank() }.mapNotNull { line ->
            val parts = line.split('\t')
            val status = parts[0].first()
            if (status == 'D') null else ChangedFile(status, parts.last())
        }
    }

    fun addedLines(path: String): List<String> =
        git("diff", "-U0", base, head, "--", path).orEmpty().lines()
            .filter { it.startsWith("+") && !it.startsWith("+++") }.map { it.substring(1) }

    /** Newline count of [path] at [rev], as the gate counts it; null when absent at that revision. */
    fun lineCount(rev: String, path: String): Int? = git("show", "$rev:$path")?.count { it == '\n' }

    fun git(vararg args: String): String? {
        val result = runner.run(listOf("git", *args), repoRoot, TIMEOUT_MS, MAX_BYTES, MAX_LINES, narrate = false)
        return if (result.exitCode == 0) result.stdout else null
    }

    companion object {
        private const val TIMEOUT_MS = 120_000L
        private const val MAX_BYTES = 16 * 1024 * 1024
        private const val MAX_LINES = 400_000
        private val CODE_EXT = listOf(".kt", ".kts", ".java", ".ts", ".tsx", ".js", ".jsx", ".mjs", ".py", ".rs", ".go", ".swift", ".sh")
        private val EXCLUDED_DIRS = Regex("""(^|/)(node_modules|vendor|dist|build|\.next|generated|gradle/wrapper)/""")
        private val TEST = Regex("""(^|/)(src/test|tests?|__tests__)/|(\.|_)(test|spec)\.[a-z]+$|Test\.kt$|_test\.py$|(^|/)test_[^/]*$""")

        fun isCode(path: String): Boolean =
            CODE_EXT.any { path.endsWith(it) } && !EXCLUDED_DIRS.containsMatchIn(path) && !path.endsWith(".min.js")

        fun isTest(path: String): Boolean = TEST.containsMatchIn(path)
    }
}

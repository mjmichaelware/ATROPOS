// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.custodian.cleanup

import atropos.core.governance.records.GovernanceRecords
import atropos.core.policy.BoundedProcessRunner
import atropos.core.policy.BoundedProcessResult
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

/** What one clean-up pass found and did. [commit] is null when nothing was committed. */
data class CleanupOutcome(
    val ran: Boolean,
    val reason: String,
    val unusedImports: Int = 0,
    val cleanedFiles: List<String> = emptyList(),
    val skippedDirtyFiles: List<String> = emptyList(),
    val unusedExports: List<UnusedExport> = emptyList(),
    val commit: String? = null
)

/**
 * SD12-AF-06. The custodian's waste clearance: removes unused imports from tracked Kotlin,
 * TypeScript and Python files and records them as one commit under the custodian's own identity.
 * Files with uncommitted changes belong to someone mid-work and are left alone. Unused exports are
 * reported, never removed (see [UnusedExportScanner]).
 */
class CustodianCleanup(
    private val repoRoot: Path,
    private val runner: BoundedProcessRunner = BoundedProcessRunner()
) {
    fun run(dryRun: Boolean = false): CleanupOutcome {
        val listed = git("ls-files")
        if (listed.exitCode != 0) return CleanupOutcome(false, "not a git work tree: ${listed.stderr.trim().take(120)}")
        val tracked = listed.stdout.lines().filter { it.isNotBlank() && !EXCLUDED.containsMatchIn(it) && it.substringAfterLast('.') in EXTENSIONS }
        val sources = tracked.mapNotNull { path ->
            runCatching { path to Files.readString(repoRoot.resolve(path), StandardCharsets.UTF_8) }.getOrNull()
        }.toMap()
        val reexports = UnusedImportScanner.pythonReexports(sources.filterKeys { it.endsWith(".py") }.values.asSequence())
        val findings = sources.mapValues { (path, text) -> UnusedImportScanner.scan(path, text, reexports).filter { it.unused.isNotEmpty() } }
            .filterValues { it.isNotEmpty() }
        val exports = UnusedExportScanner.scan(sources)
        val total = findings.values.sumOf { s -> s.sumOf { it.unused.size } }
        if (dryRun || findings.isEmpty()) {
            return CleanupOutcome(true, if (dryRun) "dry run" else "nothing to clean", total, unusedExports = exports)
        }
        val dirty = git("status", "--porcelain").stdout.lines().filter { it.length > 3 }.map { it.substring(3).trim() }.toSet()
        val cleaned = mutableListOf<String>()
        findings.forEach { (path, statements) ->
            if (path in dirty) return@forEach
            val rewritten = UnusedImportRemover.remove(sources.getValue(path), statements) ?: return@forEach
            Files.writeString(repoRoot.resolve(path), rewritten, StandardCharsets.UTF_8)
            cleaned += path
        }
        val skipped = findings.keys.filter { it in dirty }
        if (cleaned.isEmpty()) return CleanupOutcome(true, "every file with unused imports has uncommitted work", total, skippedDirtyFiles = skipped, unusedExports = exports)
        // Exact paths only, and more of them than one argument list may carry: hand git a pathspec file.
        val pathspec = Files.createTempFile("atropos-custodian-", ".paths")
        val committed = try {
            Files.write(pathspec, cleaned, StandardCharsets.UTF_8)
            git(
                "-c", "user.name=$IDENTITY_NAME", "-c", "user.email=$IDENTITY_EMAIL", "commit", "--only",
                "--pathspec-from-file=$pathspec", "-m",
                "custodian: remove unused imports from ${cleaned.size} file(s)\n\nSD12-AF-06 quiet-window clean-up. " +
                    "${exports.size} unused export(s) reported for their owners, not removed."
            )
        } finally {
            Files.deleteIfExists(pathspec)
        }
        val sha = if (committed.exitCode == 0) git("rev-parse", "HEAD").stdout.trim() else null
        GovernanceRecords.sink.emit("custodian_cleanup", mapOf(
            "unused_imports" to total, "cleaned_files" to cleaned.size, "skipped_dirty" to skipped.size,
            "unused_exports" to exports.size, "commit" to sha
        ))
        return CleanupOutcome(true, if (sha != null) "committed" else "commit failed: ${committed.stderr.trim().take(160)}",
            total, cleaned, skipped, exports, sha)
    }

    private fun git(vararg args: String): BoundedProcessResult =
        runner.run(listOf("git", *args), repoRoot, timeoutMillis = 120_000L, maxOutputBytes = 8_388_608, maxOutputLines = 200_000, narrate = false)

    companion object {
        const val IDENTITY_NAME = "ATROPOS Custodian"
        const val IDENTITY_EMAIL = "custodian@atropos.invalid"
        private val EXTENSIONS = setOf("kt", "kts", "ts", "tsx", "py")
        private val EXCLUDED = Regex("""(^|/)(node_modules|build|dist|\.next|generated|vendor)/""")
    }
}

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.worktree

import atropos.core.security.CredentialDiffGuard
import atropos.core.territory.TerritoryEnforcer
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * Moves uncommitted work between the project and an isolated worktree.
 *
 * A new worktree holds the last commit. A test run there without the work done since would judge
 * the old code and report on it as if it were the new. ATROPOS's own state folder is never moved.
 */
class WorktreeCarryOver(
    private val repoRoot: Path,
    private val gitRunner: BoundedGitWorktreeCommandRunner = BoundedGitWorktreeCommandRunner(),
    private val credentialGuard: CredentialDiffGuard = CredentialDiffGuard()
) {
    /** Makes [record]'s files match the project as it is now. Returns why it could not, or null. */
    fun bringIn(record: WorktreeRecord): String? {
        val paths = record.baselineCommit?.let { uncommitted(repoRoot, it) }
            ?: return "the project's uncommitted work could not be listed"
        for (path in paths) {
            if (path.startsWith("\"")) return "a file name git had to quote cannot be carried over: $path"
            val source = repoRoot.resolve(path).normalize()
            val target = record.worktreePath.resolve(path).normalize()
            if (Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS)) continue
            if (Files.exists(source, LinkOption.NOFOLLOW_LINKS)) copy(source, target) else Files.deleteIfExists(target)
        }
        return null
    }

    /** Files that now differ between the worktree and the project, or null when git cannot say. */
    fun changedIn(record: WorktreeRecord): List<String>? =
        record.baselineCommit?.let { uncommitted(record.worktreePath, it) }?.filter { path ->
            !sameContent(record.worktreePath.resolve(path), repoRoot.resolve(path))
        }

    /** Copies one file from the worktree into the project. Returns why it was refused, or null. */
    fun bringBack(record: WorktreeRecord, path: String): String? {
        if (WorktreePatchPaths.isUnsafeRelativePath(path)) return "unsafe path: $path"
        TerritoryEnforcer(record.territory).firstOutside(listOf(path))?.let { return "outside the step's territory: $it" }
        val source = record.worktreePath.resolve(path).normalize()
        if (!Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) return "not a regular file: $path"
        val text = runCatching { Files.readString(source) }.getOrElse { return "content could not be inspected: $path" }
        if (credentialGuard.inspectText(path, text).changed) return "the file holds a secret: $path"
        copy(source, repoRoot.resolve(path).normalize())
        return null
    }

    private fun uncommitted(directory: Path, baseline: String): List<String>? {
        val tracked = gitRunner.run(GitWorktreeOperation.DIFF_NAME_ONLY, directory, baseline)
        val untracked = gitRunner.run(GitWorktreeOperation.UNTRACKED_PATHS, directory)
        if (!tracked.ok || !untracked.ok) return null
        val listed = listOf(tracked, untracked).map { it.output.lines().filter(String::isNotBlank) }
        // The git boundary cuts long output. A list that reached its limit is not the whole list.
        if (listed.any { it.size >= MAX_LISTED_PATHS }) return null
        return listed.flatten().map { it.trim() }.filterNot { it.startsWith(".atropos/") }.distinct()
    }

    private fun copy(source: Path, target: Path) {
        target.parent?.let { Files.createDirectories(it) }
        Files.copy(
            source, target,
            StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES, LinkOption.NOFOLLOW_LINKS
        )
    }

    private fun sameContent(left: Path, right: Path): Boolean =
        Files.isRegularFile(left) == Files.isRegularFile(right) &&
            (!Files.isRegularFile(left) || Files.mismatch(left, right) == -1L)

    private companion object {
        const val MAX_LISTED_PATHS = 15_000
    }
}

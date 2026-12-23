// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.certificate

import atropos.core.policy.BoundedProcessRunner
import java.nio.file.Path

/** The commit a folder really holds: git names it, and nothing in the folder differs from it. */
class CheckedOutCommit(private val runner: BoundedProcessRunner = BoundedProcessRunner()) {

    /** Throws when the folder is not a git checkout or has changes. `.atropos` is our own record and does not count. */
    fun of(worktree: Path): String {
        val changes = git(worktree, "status", "--porcelain", "--", ".", ":(exclude).atropos")
        check(changes.isEmpty()) { "the tree differs from its commit: ${changes.lines().take(3).joinToString(", ") { it.trim() }}" }
        return git(worktree, "rev-parse", "HEAD")
    }

    private fun git(worktree: Path, vararg arguments: String): String {
        val result = runner.run(listOf("git") + arguments, worktree)
        check(result.exitCode == 0) {
            "git ${arguments.first()} failed in $worktree: ${(result.launchError ?: result.stderr).trim().take(200)}"
        }
        return result.stdout.trim()
    }
}

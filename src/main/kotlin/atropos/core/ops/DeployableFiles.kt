/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.ops

import atropos.core.policy.BoundedProcessRunner
import java.nio.file.Files
import java.nio.file.Path

/**
 * The files of a folder that may be published, by their path in it, always in the same order.
 *
 * Hidden files and folders stay out: that is where keys, history and local state live. So do links,
 * which could point at any of those.
 */
object DeployableFiles {
    private val PUBLIC_HIDDEN = setOf(".well-known")

    /** Everything a build put into [folder]. */
    fun built(folder: Path): Map<String, Path> {
        if (!Files.isDirectory(folder)) return emptyMap()
        return Files.walk(folder).use { found ->
            found.filter { file -> Files.isRegularFile(file) && !Files.isSymbolicLink(file) }
                .map { file -> folder.relativize(file) }
                .filter { path -> path.none { part -> isPrivate(part.toString()) } }
                .toList()
        }.associate { it.joinToString("/") to folder.resolve(it) }.toSortedMap()
    }

    /** The source files of a project: what its owner told git or Vercel to ignore is left out. */
    fun source(project: Path): Map<String, Path> {
        val files = built(project)
        val root = project.toAbsolutePath().normalize()
        if (generateSequence(root) { it.parent }.none { Files.exists(it.resolve(".git")) }) return files
        val kept = listed(project, "--exclude-standard")
        val ignored = if (Files.isRegularFile(project.resolve(".vercelignore"))) {
            listed(project, "--ignored", "--exclude-from=.vercelignore")
        } else {
            emptySet()
        }
        return files.filterKeys { it in kept && it !in ignored }
    }

    private fun listed(project: Path, vararg rules: String): Set<String> {
        val answer = BoundedProcessRunner().run(
            command = listOf("git", "ls-files", "-z", "--cached", "--others") + rules,
            directory = project,
            timeoutMillis = 60_000L,
            maxOutputBytes = 1 shl 20,
            maxOutputLines = 1_000
        )
        check(answer.exitCode == 0 && !answer.outputTruncated) { "git could not list the files of $project" }
        return answer.stdout.split('\u0000').filterTo(mutableSetOf()) { it.isNotBlank() }
    }

    private fun isPrivate(name: String) =
        name == "node_modules" || name.startsWith(".") && name !in PUBLIC_HIDDEN
}

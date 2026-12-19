// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.tree

import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path

/**
 * SD12-TT-04. Which purpose node owns a production file. Every production file in the tree's
 * scope must be owned by exactly one node; an unowned file serves no stated purpose.
 */
class TreeOwnership(private val tree: VerificationTree?, private val repoRoot: Path) {
    private val owners: List<Pair<String, String>> =
        tree?.root?.flatten()?.flatMap { node -> node.owns.map { it to node.id } }.orEmpty()

    /** IDs of every node owning [path] (repository-relative, forward slashes). */
    fun ownersOf(path: String): List<String> = owners.filter { (pattern, _) -> matches(pattern, path) }.map { it.second }

    fun ownerOf(path: String): String? = ownersOf(path).singleOrNull()

    fun productionFiles(): List<String> {
        val scope = tree?.scope?.ifEmpty { null } ?: DEFAULT_SCOPE
        val files = sortedSetOf<String>()
        for (pattern in scope) {
            val matcher = FileSystems.getDefault().getPathMatcher("glob:$pattern")
            val base = repoRoot.resolve(pattern.substringBefore('*').substringBeforeLast('/', ""))
            if (!Files.isDirectory(base)) continue
            Files.walk(base).use { paths ->
                paths.filter { Files.isRegularFile(it) }
                    .map { repoRoot.relativize(it).toString().replace('\\', '/') }
                    .filter { matcher.matches(Path.of(it)) }
                    .forEach { files += it }
            }
        }
        return files.toList()
    }

    /** Production files no purpose node owns. Empty is the SD12-TT-04 acceptance predicate. */
    fun unownedFiles(): List<String> = productionFiles().filter { ownersOf(it).isEmpty() }

    /** Production files owned by more than one node, which leaves responsibility shared and so unowned. */
    fun contestedFiles(): List<String> = productionFiles().filter { ownersOf(it).size > 1 }

    companion object {
        val DEFAULT_SCOPE = listOf("src/main/kotlin/**/*.kt", "core/src/commonMain/**/*.kt")

        fun matches(pattern: String, path: String): Boolean = when {
            pattern.endsWith("/**") -> path.startsWith(pattern.removeSuffix("**"))
            pattern.contains('*') -> FileSystems.getDefault().getPathMatcher("glob:$pattern").matches(Path.of(path))
            else -> path == pattern
        }
    }
}

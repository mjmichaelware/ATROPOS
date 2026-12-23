/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.ops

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

    fun of(folder: Path): Map<String, Path> {
        if (!Files.isDirectory(folder)) return emptyMap()
        return Files.walk(folder).use { found ->
            found.filter { file -> Files.isRegularFile(file) && !Files.isSymbolicLink(file) }
                .map { file -> folder.relativize(file) }
                .filter { path -> path.none { part -> isPrivate(part.toString()) } }
                .toList()
        }.associate { it.joinToString("/") to folder.resolve(it) }.toSortedMap()
    }

    private fun isPrivate(name: String) =
        name == "node_modules" || name.startsWith(".") && name !in PUBLIC_HIDDEN
}

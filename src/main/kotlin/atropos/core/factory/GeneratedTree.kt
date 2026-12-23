/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.factory

import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path

/** What is really in a generated project: its own files, without tool output or ATROPOS's records. */
object GeneratedTree {
    /** Every file, as sorted relative paths with forward slashes. */
    fun all(root: Path): List<String> {
        if (!Files.isDirectory(root)) return emptyList()
        return root.toFile().walkTopDown()
            .onEnter { it == root.toFile() || it.name !in AppFactoryRouter.IGNORED_DIRECTORY_SEGMENTS }
            .filter { Files.isRegularFile(it.toPath(), LinkOption.NOFOLLOW_LINKS) }
            .map { it.relativeTo(root.toFile()).invariantSeparatorsPath }
            .sorted().toList()
    }

    /** Only the files that can be read as text. */
    fun files(root: Path): List<String> =
        all(root).filter { it.substringAfterLast('.', "").lowercase() !in AppFactoryRouter.BINARY_EXTENSIONS }

    /** The SHA-256 of every file, by relative path. */
    fun hashes(root: Path): Map<String, String> = all(root).associateWith { AppFileHelper.sha256(root.resolve(it)) }
}

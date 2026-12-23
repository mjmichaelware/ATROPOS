/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.factory

import java.nio.file.Files
import java.nio.file.Path

/** How the program of a small project is started, for the languages that need no build before it. */
object ProjectStart {
    private val COMMANDS = mapOf(
        "main.py" to listOf("python3", "main.py"),
        "src/main.ts" to listOf("node", "src/main.ts")
    )

    /** Null when ATROPOS does not know how to start it. */
    fun command(project: Path): List<String>? =
        COMMANDS.entries.firstOrNull { Files.isRegularFile(project.resolve(it.key)) }?.value
}

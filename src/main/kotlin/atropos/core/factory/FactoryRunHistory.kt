/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.factory

import java.nio.file.Files
import java.nio.file.Path

/** What became of the factory runs of one folder, read from what each run wrote down about itself. */
class FactoryRunHistory(private val repoRoot: Path) {
    /** The newest first. [unreadable] are runs whose record cannot be understood. */
    data class Runs(val known: List<FactoryRunHandoffState>, val unreadable: List<String>)

    fun read(): Runs {
        val folder = repoRoot.resolve(".atropos/runs")
        if (!Files.isDirectory(folder)) return Runs(emptyList(), emptyList())
        val records = Files.newDirectoryStream(folder).use { runs ->
            runs.map { it.resolve("factory-handoff.md") }.filter(Files::isRegularFile)
        }.sortedByDescending { Files.getLastModifiedTime(it) }
        val unreadable = mutableListOf<String>()
        val known = records.mapNotNull { record ->
            val runId = record.parent.fileName.toString()
            runCatching { FactoryRunHandoff.read(repoRoot, runId) }.onFailure { unreadable += runId }.getOrNull()
        }
        return Runs(known, unreadable)
    }
}

/** Finished means that nothing is left, nothing failed and the result was committed. */
val FactoryRunHandoffState.finished: Boolean
    get() = openWork == 0 && failedAtomIds.isEmpty() && blockedAtomIds.isEmpty() && lastGoodCommit != null

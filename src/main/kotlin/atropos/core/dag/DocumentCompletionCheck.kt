/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.dag

import atropos.core.AtroposRepoRootLocator
import atropos.core.specgraph.CompletionReport
import atropos.core.specgraph.DocumentNotRead
import atropos.core.specgraph.DocumentReader
import atropos.core.specgraph.DocumentText
import atropos.core.specgraph.ReadAtom
import java.nio.file.Files
import java.nio.file.Path

/**
 * Holds every document that was taken in against the repository and writes into the graph what was
 * found. A demand counts as done only here, and it is open again as soon as it is no longer found.
 */
class DocumentCompletionCheck(
    private val repoRoot: Path = AtroposRepoRootLocator.resolve(),
    private val dagService: DagService = DagService(DagStore(repoRoot), repoRoot),
    private val hold: (Map<String, String>, Path) -> CompletionReport = { documents, built ->
        DocumentReader(repoRoot).complete(documents, built)
    }
) {
    /** Null while no document was taken in. Throws [DocumentNotRead] when nobody could compare them. */
    fun check(): CompletionReport? {
        val paths = DagStore(repoRoot).loadDocuments().map { it.originalPath }.distinct()
        if (paths.isEmpty()) return null
        val gone = paths.filterNot { Files.isRegularFile(Path.of(it)) }
        if (gone.isNotEmpty()) throw DocumentNotRead("no longer there: ${gone.joinToString(", ")}")
        val names = paths.associateWith(::shown)
        val report = hold(paths.associate { names.getValue(it) to DocumentText.of(Path.of(it)) }, repoRoot)
        paths.forEach { path ->
            val asked = report.found.filter { it.document == names[path] && it.strength != "may" }
            dagService.markDemands(path, asked.associate { demand ->
                val id = ReadAtom.idOf(demand.statement)
                DAGNode(id = id, requirementId = id, wording = demand.statement) to
                    if (demand.kept) DAGNodeState.COMPLETED else DAGNodeState.PENDING
            })
        }
        return report
    }

    private fun shown(path: String): String {
        val root = repoRoot.toAbsolutePath().normalize()
        val file = Path.of(path).toAbsolutePath().normalize()
        return if (file.startsWith(root)) root.relativize(file).toString() else file.toString()
    }
}

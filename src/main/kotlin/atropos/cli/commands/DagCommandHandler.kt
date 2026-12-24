/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.cli.commands

import atropos.core.dag.DagService
import atropos.core.dag.DocumentIngestionService

/**
 * `/dag` — Phase 16 requirement DAG status, ingestion, and HIG.
 *
 * This is a surface over the existing [DagService] and [DocumentIngestionService].
 * It builds no graph and holds no node state of its own — the non-duplication
 * law means there is exactly one DAG owner, and a CLI handler is not it.
 */
class DagCommandHandler(
    private val dagService: DagService = DagService(),
    private val ingestion: DocumentIngestionService = DocumentIngestionService()
) {
    fun handle(args: List<String>): String = when (args.firstOrNull()) {
        "status" -> status()
        "ingest" -> ingest(args)
        "runnable" -> runnable()
        "cycles" -> cycles()
        "hig" -> hig()
        "snapshot" -> snapshot()
        else -> "usage: /dag status|ingest|runnable|cycles|hig|snapshot"
    }

    private fun status(): String =
        "DAG: ${dagService.getAllNodes().size} nodes, ${dagService.runnableNodes().size} runnable"

    private fun ingest(args: List<String>): String {
        if (args.size < 2) return "usage: /dag ingest <file-path>"
        val result = ingestion.ingestFile(args[1])
        val document = result.document ?: return "ingestion failed: ${result.errors.joinToString("; ")}"
        if (!result.success) return "${document.id}: ${result.errors.joinToString("; ")}"
        val questions = result.questions.joinToString("") { "\n  for you to decide: $it" }
        return "ingested: ${document.id} (${result.requirements.size} demands understood)$questions"
    }

    private fun runnable(): String {
        val nodes = dagService.runnableNodes()
        if (nodes.isEmpty()) return "no runnable DAG nodes"
        return nodes.joinToString("\n") { "  ${it.id}: req=${it.requirementId} state=${it.state}" }
    }

    private fun cycles(): String {
        val cycles = dagService.detectCycles()
        if (cycles.isEmpty()) return "no cycles detected"
        return cycles.joinToString("\n") { "  cycle: ${it.joinToString(" -> ")}" }
    }

    /** How much is still open. Only a check that found a demand in the repository counts it as done. */
    private fun hig(): String {
        val hig = dagService.hig() ?: return "unknown: no document was read yet"
        return "${hig.higFormatted} (${hig.absent} absent, ${hig.implemented} found in the repository / ${hig.total} total)"
    }

    private fun snapshot(): String {
        val snapshot = dagService.dagSnapshot()
        return "DAG snapshot: ${snapshot.nodes.size} nodes, " +
            "${snapshot.sourceDocumentIds.size} documents, version ${snapshot.version}"
    }
}

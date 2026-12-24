/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.dag

import atropos.core.specgraph.DocumentNotRead
import atropos.core.specgraph.foundAtom
import atropos.core.specgraph.readAtom
import atropos.core.specgraph.readingOf
import atropos.core.specgraph.reportOf
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@Charter(
    id = "CH-completion-check-01",
    guards = ["SD12-AF-07"],
    statement = "If the graph says that something is done, then a check found it in what was built, and it is open again once it is gone.",
    hit = "Found demands are complete, the others are not, and with nothing read the state is unknown.",
    miss = "An empty graph counts as finished, or a demand stays complete after its code was removed.",
    reviewBy = "2027-06-23"
)
class DocumentCompletionCheckTest {

    private val root: Path = Files.createTempDirectory("completion-check-")
    private val graph = DagService(DagStore(root), root)
    private val receipt = "The till must print a receipt."
    private val price = "Every plant must show its price."

    private fun ingest() {
        Files.writeString(root.resolve("plan.md"), "$receipt\n$price\nIt may play music.\n")
        val service = DocumentIngestionService(root, read = {
            readingOf(readAtom(1, receipt), readAtom(2, price, needs = listOf(1)), readAtom(3, "It may play music.", strength = "may"))
        })
        assertTrue(service.ingestFile("plan.md").success)
    }

    /** Finds a demand when a file in the repository holds its words. */
    private fun check() = DocumentCompletionCheck(root) { documents, built ->
        val made = Files.readString(built.resolve("shop.txt"))
        reportOf(*listOf(receipt, price).map { foundAtom(it, if (it in made) "kept" else "missing", documents.keys.single()) }.toTypedArray())
    }.check()

    private fun done() = graph.getAllNodes().filter { it.state == DAGNodeState.COMPLETED }.map { it.wording }

    @Test
    fun `nothing read is unknown and not finished`() {
        assertNull(graph.hig())
        assertNull(check())
        assertNull(graph.hig())
    }

    @Test
    fun `a demand is done when it is found and open again when it is gone`() {
        ingest()
        assertEquals(emptyList(), done())
        Files.writeString(root.resolve("shop.txt"), receipt)
        assertEquals(listOf(price), assertNotNull(check()).open.map { it.statement })
        assertEquals(listOf(receipt), done())
        assertEquals(1, graph.hig()?.absent)

        Files.writeString(root.resolve("shop.txt"), "$receipt $price")
        check()
        assertEquals(0.0, graph.hig()?.hig)
        assertEquals(listOf(graph.getAllNodes().first { it.wording == receipt }.id), graph.getAllNodes().first { it.wording == price }.dependencies)

        Files.writeString(root.resolve("shop.txt"), price)
        check()
        assertEquals(listOf(price), done())
    }

    @Test
    fun `a document that is gone or that nobody could compare changes nothing`() {
        ingest()
        assertFailsWith<DocumentNotRead> { DocumentCompletionCheck(root) { _, _ -> throw DocumentNotRead("nobody answers") }.check() }
        Files.delete(root.resolve("plan.md"))
        assertTrue("plan.md" in assertFailsWith<DocumentNotRead> { check() }.message.orEmpty())
        assertEquals(2, graph.hig()?.absent)
    }
}

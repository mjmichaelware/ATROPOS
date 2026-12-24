package atropos.core.dag

import atropos.core.specgraph.DocumentNotRead
import atropos.core.specgraph.DocumentReading
import atropos.core.specgraph.readAtom
import atropos.core.specgraph.readingOf
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@Charter(
    id = "CH-ingestion-01",
    guards = ["SD12-AF-02"],
    statement = "If a document is taken in, then the graph holds what a reader understood of all of it, and an unread document is stored as unread.",
    hit = "Every demand has its lines and its strength, reading the same file again changes nothing, and what it no longer asks for is gone.",
    miss = "Demands are guessed from words, the end of a long file is dropped, or an unread file counts as taken in.",
    reviewBy = "2027-06-23"
)
class DocumentIngestionServiceTest {
    private val root: Path = Files.createTempDirectory("ingest-")
    private val graph = DagService(DagStore(root), root)
    private val text = "# Shop\nThe till must print a receipt.\n## Plants\nEvery plant must show its price.\nIt may play music.\n"

    private fun ingest(reading: DocumentReading, content: String = text): DocumentIngestionService.IngestionResult {
        Files.writeString(root.resolve("plan.md"), content)
        return DocumentIngestionService(root, read = { assertEquals(content, it); reading }).ingestFile("plan.md")
    }

    private val till = readAtom(2, "The till must print a receipt.", kinds = listOf("DATA"))
    private val price = readAtom(4, "Every plant must show its price.", strength = "should", needs = listOf(2), ways = listOf("story"))

    @Test
    fun `a demand keeps its lines, its strength and what it needs`() {
        val result = ingest(readingOf(till, price, readAtom(5, "It may play music.", strength = "may"), questions = listOf("lines 5-5: which music?")))
        assertTrue(result.success, "${result.errors}")
        val (first, second, third) = result.requirements
        assertEquals(listOf("L2-L2", "L4-L4", "L5-L5"), result.requirements.map { it.sourceCoordinates })
        assertEquals(listOf(1, 5, 9), result.requirements.map { it.priority })
        assertEquals(RequirementType.STORE, first.type)
        assertEquals(listOf(RequirementClassification.EXPLICIT, RequirementClassification.INFERRED), listOf(first.classification, second.classification))
        assertEquals(listOf(first.id), second.dependencies)
        assertEquals(listOf("Shop", "Plants"), result.document?.sections?.map { it.heading })
        assertFalse(first.sourceSectionId == second.sourceSectionId)
        assertEquals(listOf("lines 5-5: which music?"), result.questions)
        assertFalse(graph.getAllNodes().any { it.id == third.id })
    }

    @Test
    fun `the same file again changes nothing, and what it no longer asks for is gone`() {
        ingest(readingOf(till, price))
        val before = graph.getAllNodes().toSet()
        ingest(readingOf(till, price))
        assertEquals(before, graph.getAllNodes().toSet())
        ingest(readingOf(till), "The till must print a receipt.\n")
        assertEquals(listOf(till.statement), graph.getAllNodes().map { it.wording })
    }

    @Test
    fun `demands that contradict each other wait for the author`() {
        val result = ingest(readingOf(till, price, questions = listOf("which one stands?"), disputed = setOf(4)))
        assertEquals(listOf(till.statement), result.requirements.map { it.canonicalWording })
        assertEquals(listOf(till.statement), graph.getAllNodes().map { it.wording })
        assertEquals(listOf("which one stands?"), result.questions)
    }

    @Test
    fun `an unread document is stored as unread`() {
        Files.writeString(root.resolve("plan.md"), text)
        val result = DocumentIngestionService(root, read = { throw DocumentNotRead("no model is set up") }).ingestFile("plan.md")
        assertFalse(result.success)
        assertContains(result.errors.single(), "no model is set up")
        assertEquals(listOf(result.document?.id), DagStore(root).loadDocuments().map { it.id })
        assertNull(graph.hig())
    }

    @Test
    fun `what cannot be opened is not stored`() {
        assertNull(DocumentIngestionService(root).ingestFile("missing.md").document)
        assertContains(DocumentIngestionService(root).ingestFile("film.mp4").errors.single(), "unsupported format")
        assertEquals(emptyList(), DagStore(root).loadDocuments())
    }
}

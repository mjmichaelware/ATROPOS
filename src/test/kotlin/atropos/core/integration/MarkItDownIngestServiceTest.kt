/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.integration

import atropos.core.dag.DocumentIngestionService
import atropos.core.specgraph.readAtom
import atropos.core.specgraph.readingOf
import atropos.core.verification.charter.Charter
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.json.JSONObject

@Charter(
    id = "CH-markitdown-01",
    guards = ["SD12-AF-02"],
    statement = "If a document is converted, then what is taken in is the text the converter gave for that document, letter by letter.",
    hit = "The converter is asked for the document in the form it understands, and tabs, backslashes and accents arrive unchanged.",
    miss = "An error message or a notice is stored as if it were the document, or its characters are changed.",
    reviewBy = "2027-06-23"
)
class MarkItDownIngestServiceTest {
    @Test
    fun markitdown_result_becomes_hashed_markdown_and_dag_document() {
        val root = Files.createTempDirectory("markitdown-ingest")
        val source = Files.writeString(root.resolve("my notes.txt"), "source")
        val converted = "# Übersicht\n\nMust verify\tC:\\notes \"now\""
        val asked = mutableListOf<String>()
        val service = MarkItDownIngestService(root, ingest = DocumentIngestionService(root, read = {
            readingOf(readAtom(3, "The notes must be verified."))
        })) { _, _, arguments, _ ->
            asked += JSONObject(arguments).getString("uri")
            McpToolCallResult("the envelope it came in", McpEvidenceRef("evidence-hash", null, null), converted)
        }
        val result = service.ingest("my notes.txt")
        assertEquals(source, Path.of(URI(asked.single())))
        assertEquals(converted, Files.readString(result.markdownPath))
        assertTrue(result.markdownSha256.length == 64)
        assertEquals(1, result.requirements)
        assertNull(result.notRead)
        assertTrue(Files.exists(root.resolve(".atropos/dag")))
    }

    @Test
    fun what_was_not_converted_is_not_taken_in() {
        val root = Files.createTempDirectory("markitdown-refused")
        val service = MarkItDownIngestService(root) { _, _, _, _ -> error("MCP tool 'convert_to_markdown' failed: no such file") }
        Files.writeString(root.resolve("source.html"), "<p>source</p>")
        assertFailsWith<IllegalStateException> { service.ingest("source.html") }
        assertFalse(Files.exists(root.resolve(".atropos/mcp/ingest")))
    }

    @Test
    fun oversized_source_is_rejected_before_mcp_call() {
        val root = Files.createTempDirectory("markitdown-size")
        Files.write(root.resolve("source.bin"), ByteArray(8 * 1024 * 1024 + 1))
        var called = false
        val service = MarkItDownIngestService(root) { _, _, _, _ ->
            called = true
            error("MCP must not be called for an oversized source")
        }

        assertFailsWith<IllegalArgumentException> { service.ingest("source.bin") }
        assertTrue(!called)
    }
}

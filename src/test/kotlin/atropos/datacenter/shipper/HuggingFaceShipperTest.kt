/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.datacenter.shipper

import atropos.core.verification.charter.Charter
import atropos.datacenter.storage.NeurodevelopmentalTelemetryStreamer
import atropos.datacenter.storage.TelemetryStreamBatch
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.json.JSONObject

@Charter(
    id = "CH-dataset-history-01",
    guards = ["SD12-AF-02"],
    statement = "If a batch is reported as shipped, then the dataset accepted it and still holds every record it had before.",
    hit = "The batch arrives once as its own file and once at the end of the unchanged history.",
    miss = "The history is replaced because it could not be read, or a refused batch counts as shipped.",
    reviewBy = "2027-06-23"
)
class HuggingFaceShipperTest {
    /** Stands in for the dataset: one history file, and the commits it was asked to make. */
    private val commits = CopyOnWriteArrayList<Map<String, String>>()
    private var history = 200 to "{\"id\":1}\n"
    private var answers = listOf(200)
    private val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)

    init {
        server.createContext("/") { exchange ->
            val asked = exchange.requestBody.readAllBytes().decodeToString()
            val (status, text) = if (exchange.requestMethod == "GET") history else {
                commits += filesIn(asked)
                answers[minOf(commits.size, answers.size) - 1] to "{}"
            }
            exchange.sendResponseHeaders(status, text.length.toLong())
            exchange.responseBody.use { it.write(text.toByteArray()) }
        }
        server.start()
    }

    @AfterTest
    fun stop() = server.stop(0)

    @Test
    fun a_batch_is_added_to_the_history_and_replaces_nothing() {
        assertTrue(shipper().streamBatch(listOf(mapOf("id" to 2), mapOf("id" to 3))))

        val files = commits.single()
        assertEquals(2, files.size)
        assertEquals("{\"id\":1}\n{\"id\":2}\n{\"id\":3}\n", files[HISTORY])
        assertEquals("{\"id\":2}\n{\"id\":3}\n", files.filterKeys { it != HISTORY }.values.single())
    }

    @Test
    fun the_first_batch_starts_the_history() {
        history = 404 to "Entry not found"

        assertTrue(shipper().streamBatch(listOf(mapOf("id" to 1))))

        assertEquals("{\"id\":1}\n", commits.single()[HISTORY])
    }

    @Test
    fun a_history_that_cannot_be_read_is_never_replaced() {
        val unreadable = listOf(500 to "error", 401 to "sign in", 200 to "version https://git-lfs.github.com/spec/v1\noid sha256:ab\n")
        for (answer in unreadable) {
            history = answer
            assertFalse(shipper().streamBatch(listOf(mapOf("id" to 2))), "$answer")
        }
        assertEquals(0, commits.size)
    }

    @Test
    fun a_batch_counts_as_shipped_only_when_it_was_accepted() {
        answers = listOf(429, 200)
        assertTrue(shipper().streamBatch(listOf(mapOf("id" to 2))))
        assertEquals(2, commits.size)

        commits.clear()
        answers = listOf(429)
        assertFalse(shipper().streamBatch(listOf(mapOf("id" to 2))))
        assertEquals(3, commits.size)

        commits.clear()
        answers = listOf(403)
        assertFalse(shipper().streamBatch(listOf(mapOf("id" to 2))))
        assertEquals(1, commits.size)

        commits.clear()
        assertFalse(shipper(key = "").streamBatch(listOf(mapOf("id" to 2))))
        assertEquals(0, commits.size)
    }

    @Test
    fun a_harvest_batch_is_stored_once() {
        val streamer = NeurodevelopmentalTelemetryStreamer(hfDatasetRepo = "owner/data", supabaseUrl = "", shipper = shipper())

        val report = streamer.dispatchAndVerifySync(TelemetryStreamBatch("b1", "t1", 1, "{\"id\":2}", "root"))

        assertTrue(report.primaryHfSuccess)
        assertFalse(report.backupSupabaseSuccess)
        assertEquals(mapOf("telemetry/batches/b1.jsonl" to "{\"id\":2}\n", HISTORY to "{\"id\":1}\n{\"id\":2}\n"), commits.single())
    }

    private fun shipper(key: String = "secret-token") =
        HuggingFaceShipper("owner/data", key, "http://127.0.0.1:${server.address.port}", firstWaitMillis = 1)

    private fun filesIn(body: String): Map<String, String> = body.trim().lines().map(::JSONObject)
        .filter { it.getString("key") == "file" }
        .map { it.getJSONObject("value") }
        .associate { it.getString("path") to Base64.getDecoder().decode(it.getString("content")).decodeToString() }

    private companion object {
        const val HISTORY = "telemetry/telemetry.jsonl"
    }
}

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.benchmark

import atropos.core.github.GitHubActionsCheckDispatcher
import atropos.core.verification.charter.Charter
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import org.json.JSONObject

@Charter(
    id = "CH-remote-benchmark-01",
    guards = ["SD12-AF-02"],
    statement = "If a benchmark score is reported, then it is counted from the result files of that batch and from nothing else.",
    hit = "Two results out of three read as two finished; a receipt exists only when every instance has a result.",
    miss = "A score appears for a batch that never started, or an instance without a result counts as passed.",
    reviewBy = "2027-06-23"
)
class RemoteBenchmarkOrchestratorTest {
    private val root = Files.createTempDirectory("atropos-remote-benchmark-")
    private val received = mutableListOf<Pair<String, String>>()
    private var answer = 204
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange ->
            received += exchange.requestURI.path to exchange.requestBody.readBytes().decodeToString()
            exchange.sendResponseHeaders(answer, -1)
            exchange.close()
        }
        start()
    }
    private val orchestrator = RemoteBenchmarkOrchestrator(
        GitHubActionsCheckDispatcher("http://127.0.0.1:${server.address.port}") { "test" }, root
    )
    private val batch = BenchmarkMatrixJob("batch-1", listOf("a__a-1", "b__b-2", "c__c-3"), "local", 2)

    @AfterTest
    fun stop() = server.stop(0)

    private fun result(instance: String, text: String) {
        val folder = Files.createDirectories(root.resolve(".atropos/evidence/swe-bench/batch-1/results"))
        Files.writeString(folder.resolve("$instance.json"), text)
    }

    @Test
    fun a_batch_is_sent_to_github_with_its_instances() {
        orchestrator.triggerRemoteBatch("owner", "repo", batch)

        val (path, body) = received.single()
        val payload = JSONObject(body).getJSONObject("client_payload")
        assertEquals("/repos/owner/repo/dispatches", path)
        assertEquals("swe_bench_matrix_batch", JSONObject(body).getString("event_type"))
        assertEquals(batch.instanceSlice, payload.getJSONArray("instances").map { it.toString() })
        assertEquals(0, orchestrator.pollBatchProgress("batch-1").completed)
    }

    @Test
    fun a_batch_github_refused_was_never_started() {
        answer = 404

        assertFailsWith<IllegalStateException> { orchestrator.triggerRemoteBatch("owner", "repo", batch) }
        assertFailsWith<IllegalStateException> { orchestrator.pollBatchProgress("batch-1") }
    }

    @Test
    fun the_score_is_counted_from_the_result_files() {
        orchestrator.triggerRemoteBatch("owner", "repo", batch)
        result("a__a-1", """{"resolved": true}""")
        result("b__b-2", """{"resolved": false}""")
        result("c__c-3", """{"resolved": tr""")
        result("z__z-9", """{"resolved": true}""")

        assertEquals(BenchmarkRunProgress(3, 2, 1, 1, 0.5), orchestrator.pollBatchProgress("batch-1"))
        val open = assertFailsWith<IllegalStateException> { orchestrator.aggregateEvaluationReceipts("batch-1") }
        assertTrue(open.message.orEmpty().contains("c__c-3"), open.message)
    }

    @Test
    fun a_receipt_covers_every_result_and_changes_with_them() {
        orchestrator.triggerRemoteBatch("owner", "repo", batch)
        batch.instanceSlice.forEach { result(it, """{"resolved": true}""") }
        val first = orchestrator.aggregateEvaluationReceipts("batch-1")
        result("b__b-2", """{"resolved": false}""")
        val second = orchestrator.aggregateEvaluationReceipts("batch-1")

        assertEquals(3, first.progress.passed)
        assertEquals(2, second.progress.passed)
        assertNotEquals(first.resultsSha256, second.resultsSha256)
    }
}

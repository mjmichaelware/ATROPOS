/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.bridge

import atropos.bridge.http.HttpRequest
import atropos.bridge.http.HttpResponse
import atropos.bridge.queue.AgentQueueWorkRunner
import atropos.core.AtroposConfig
import atropos.core.agent.AgentContextCollector
import atropos.core.agent.AgentQueueService
import atropos.core.agent.AgentQueueState
import atropos.core.interrupt.InterruptRegistry
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.json.JSONObject

@Charter(
    id = "CH-interrupt-routes-01",
    guards = ["SD12-AF-02"],
    statement = "If a client stops an entry or freezes the queue, then the answer states what really happened to it.",
    hit = "The id is read from where the web app sends it, the entry is stopped, and the freeze can be read back.",
    miss = "The client is told it worked for an entry that does not exist or was not stopped.",
    reviewBy = "2027-06-23"
)
class InterruptRoutesTest {
    private val root = Files.createTempDirectory("interrupt-routes")
    private val queue = AgentQueueService(AtroposConfig.load(), AgentContextCollector(repoRoot = root))
    private val table = BridgeRoutes(work = AgentQueueWorkRunner(queue) { "nobody" }, repoRoot = root).table()

    @AfterTest
    fun nobody_is_asked_to_stop() = InterruptRegistry.controller.clear()

    private fun call(method: String, path: String, body: String = ""): HttpResponse =
        table.resolve(HttpRequest(method, path, emptyMap(), emptyMap(), body))

    /** What the web app sends. */
    private fun id(id: String) = JSONObject().put("id", id).put("decidedBy", "web-cockpit").toString()

    @Test
    fun `cancelling reads the id from the body as well`() {
        val entry = queue.enqueue("a note")
        assertEquals(200, call("POST", "/v1/queue/cancel", id(entry.id)).status)
        val cancelled = queue.resolve(entry.id)!!
        assertEquals(AgentQueueState.CANCELLED, cancelled.state)
        assertTrue("web-cockpit" in cancelled.cancellationReason.orEmpty())
        assertEquals(400, call("POST", "/v1/queue/cancel", "{}").status)
    }

    @Test
    fun `a stop says what became of the entry`() {
        val entry = queue.enqueue("a note")
        val first = JSONObject(call("POST", "/v1/queue/hard-interrupt", id(entry.id)).body)
        assertTrue(first.getBoolean("terminal"))
        assertTrue(first.getBoolean("changed"))
        assertEquals("CANCELLED", first.getString("state"))
        assertEquals(false, JSONObject(call("POST", "/v1/queue/hard-interrupt", id(entry.id)).body).getBoolean("changed"))
        assertEquals(404, call("POST", "/v1/queue/hard-interrupt", id("queue-\"nobody")).status)
    }

    @Test
    fun `a freeze can be read back and released`() {
        fun frozen(method: String, path: String) = JSONObject(call(method, path, if (method == "POST") id("") else "").body).getBoolean("frozen")
        assertEquals(false, frozen("GET", "/v1/queue/freeze"))
        assertEquals(true, frozen("POST", "/v1/queue/freeze"))
        assertEquals(true, frozen("GET", "/v1/queue/freeze"))
        assertTrue("frozen" in call("POST", "/v1/queue/run").body)
        assertEquals(false, frozen("POST", "/v1/queue/resume"))
        assertEquals(501, BridgeRoutes().table().resolve(HttpRequest("GET", "/v1/queue/freeze", emptyMap(), emptyMap(), "")).status)
    }
}

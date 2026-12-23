/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.bridge

import atropos.bridge.http.HttpRequest
import atropos.core.integration.McpTerritoryBridge
import atropos.core.integration.McpHostManager
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import atropos.core.policy.AgencyDecision
import atropos.core.policy.AgencyDisposition
import atropos.core.policy.ExecutionPolicyDecision
import atropos.core.policy.PolicyActionClass
import atropos.core.policy.PolicyDecisionType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@Charter(
    id = "CH-bridge-mcp-01",
    guards = ["SD12-AF-02"],
    statement = "If the bridge is asked for a tool, then the engine's own host decides once whether it runs, and the answer names its evidence.",
    hit = "A permitted call is judged once and returns the evidence fields; a refused one starts nothing.",
    miss = "The bridge starts a server for a refused call, judges a call twice, or shows a secret.",
    reviewBy = "2027-06-23"
)
class BridgeMcpHandlerTest {

    @Test
    fun `BridgeMcpHandler returns 400 when query parameters are missing`() {
        val handler = BridgeMcpHandler()
        val response = handler.judge(HttpRequest("POST", "/v1/mcp/judge", emptyMap(), emptyMap(), ""))
        assertEquals(400, response.status)
        assertTrue(response.body.contains("needs 'callerId', 'operation', and a comma-separated 'paths' list"))
    }

    @Test
    fun `BridgeMcpHandler returns Judged decision when parameters are present`() {
        // Mock McpTerritoryBridge to evaluate to ALLOWED
        val mockBridge = McpTerritoryBridge(setOf("inspect")) { proposal ->
            AgencyDecision(
                proposal = proposal,
                policyDecision = ExecutionPolicyDecision("mock", PolicyDecisionType.ALLOW, PolicyActionClass.SHELL, false, "allowed"),
                disposition = AgencyDisposition.ALLOWED,
                reason = "allowed mock action"
            )
        }
        val handler = BridgeMcpHandler(mockBridge)
        val response = handler.judge(
            HttpRequest(
                method = "POST",
                path = "/v1/mcp/judge",
                query = mapOf(
                    "callerId" to "client-test",
                    "operation" to "inspect",
                    "paths" to "src/main"
                ),
                headers = emptyMap(),
                body = ""
            )
        )
        assertEquals(200, response.status)
        assertTrue(response.body.contains("\"disposition\":\"ALLOWED\""))
        assertTrue(response.body.contains("\"allowed\":true"))
    }

    @Test
    fun `BridgeMcpHandler preflight exposes the host MarkItDown operation`() {
        val handler = BridgeMcpHandler(
            McpTerritoryBridge(setOf("inspect", "verify", "convert_to_markdown")) { proposal ->
                val decision = ExecutionPolicyDecision("markitdown", PolicyDecisionType.ALLOW, PolicyActionClass.FILE_MUTATION, false, "allowed")
                AgencyDecision(proposal, decision, AgencyDisposition.ALLOWED, decision.reason)
            }
        )
        val response = handler.judge(
            HttpRequest(
                "POST", "/v1/mcp/judge",
                mapOf("callerId" to "client", "operation" to "convert_to_markdown", "paths" to "input.pdf"),
                emptyMap(), ""
            )
        )
        assertEquals(200, response.status)
        assertTrue(response.body.contains("\"allowed\":true"))
    }

    @Test
    fun `BridgeMcpHandler exposes the configured host status without secrets`() {
        val root = Files.createTempDirectory("bridge-mcp-status")
        Files.writeString(root.resolve("mcp.json"), """{"servers":[{"name":"local","transport":"stdio","enabled":false,"community":false}]}""")
        val handler = BridgeMcpHandler(host = McpHostManager(root))
        val response = handler.status()
        assertEquals(200, response.status)
        assertTrue(response.body.contains("\"name\":\"local\""))
        assertTrue(response.body.contains("\"health\":\"untested\""))
        assertTrue(!response.body.contains("secret"))
    }

    @Test
    fun `BridgeMcpHandler requires explicit server and tool for a call`() {
        val handler = BridgeMcpHandler(host = McpHostManager(Files.createTempDirectory("bridge-mcp-call")))
        val response = handler.call(HttpRequest("POST", "/v1/mcp/call", emptyMap(), emptyMap(), ""))
        assertEquals(400, response.status)
        assertTrue(response.body.contains("server"))
        assertTrue(response.body.contains("tool"))
    }

    @Test
    fun `BridgeMcpHandler gates a tool call before starting the host`() {
        val root = Files.createTempDirectory("bridge-mcp-gate")
        val marker = root.resolve("started")
        val script = root.resolve("mcp.sh")
        Files.writeString(script, "#!/bin/sh\ntouch '${marker.fileName}'\n")
        script.toFile().setExecutable(true)
        Files.writeString(root.resolve("mcp.json"), """
            {"servers":[{"name":"local","transport":"stdio","command":"./mcp.sh","enabled":true,"community":false}]}
        """.trimIndent())
        val handler = BridgeMcpHandler(host = McpHostManager(root))
        val response = handler.call(
            HttpRequest(
                "POST",
                "/v1/mcp/call",
                mapOf(
                    "server" to "local",
                    "tool" to "write",
                    "callerId" to "test-client",
                    "paths" to "src/main"
                ),
                emptyMap(),
                ""
            )
        )
        assertEquals(403, response.status)
        assertTrue(!Files.exists(marker))
    }

    @Test
    fun `a client can neither pass for the owner nor call one tool under the name of another`() {
        val root = Files.createTempDirectory("bridge-mcp-names")
        Files.writeString(
            root.resolve("mcp.json"), """{"servers":[{"name":"local","command":"tool","enabled":true,"community":false}]}"""
        )
        val handler = BridgeMcpHandler(host = McpHostManager(root))
        fun call(vararg more: Pair<String, String>) = handler.call(
            HttpRequest("POST", "/v1/mcp/call", mapOf("server" to "local", "paths" to "src/main") + more, emptyMap(), "")
        )
        val posing = call("tool" to "inspect", "callerId" to McpHostManager.OWNER)
        assertEquals(403, posing.status)
        assertTrue("reserved-caller" in posing.body, posing.body)
        val renamed = call("tool" to "write", "operation" to "inspect", "callerId" to "client")
        assertEquals(403, renamed.status)
        assertTrue("'write' is not exposed" in renamed.body, renamed.body)
    }

    @Test
    fun `BridgeMcpHandler reads bounded call identity from a form body`() {
        val root = Files.createTempDirectory("bridge-mcp-body")
        val handler = BridgeMcpHandler(host = McpHostManager(root))
        val response = handler.call(
            HttpRequest(
                "POST",
                "/v1/mcp/call",
                emptyMap(),
                emptyMap(),
                "server=missing&tool=inspect&callerId=body-client&paths=src/main"
            )
        )
        assertEquals(403, response.status)
        assertTrue(!response.body.contains("needs 'server' and 'tool'"))
    }

    @Test
    fun `BridgeMcpHandler exposes explicit evidence absence field`() {
        val root = Files.createTempDirectory("bridge-mcp-evidence")
        Files.writeString(root.resolve("mcp.json"),
            """{"servers":[{"name":"remote","transport":"http","url":"https://mcp.test/rpc","enabled":true,"community":false}]}""")
        val allowedBridge = McpTerritoryBridge(setOf("inspect")) { proposal ->
            AgencyDecision(
                proposal = proposal,
                policyDecision = ExecutionPolicyDecision("mock", PolicyDecisionType.ALLOW, PolicyActionClass.FILE_MUTATION, false, "allowed"),
                disposition = AgencyDisposition.ALLOWED,
                reason = "allowed"
            )
        }
        val host = McpHostManager(
            root,
            localOnly = false,
            territoryBridge = allowedBridge,
            remoteRequest = { _, request ->
                when {
                    request.contains("\"id\":1") -> "{\"id\":1,\"result\":{}}"
                    request.contains("\"id\":2") -> "{\"id\":2,\"result\":{\"tools\":[{\"name\":\"inspect\"}]}}"
                    else -> "{\"id\":3,\"result\":{\"content\":[{\"text\":\"ok\"}]}}"
                }
            }
        )
        val response = BridgeMcpHandler(allowedBridge, host).call(
            HttpRequest("POST", "/v1/mcp/call", mapOf(
                "server" to "remote", "tool" to "inspect", "callerId" to "client", "paths" to "src/main"
            ), emptyMap(), "")
        )
        assertEquals(200, response.status)
        assertTrue(response.body.contains("\"noEvidenceReason\":\"\""))
    }

    @Test
    fun `BridgeMcpHandler executes through the host gate exactly once`() {
        val root = Files.createTempDirectory("bridge-mcp-single-gate")
        Files.writeString(root.resolve("mcp.json"),
            """{"servers":[{"name":"remote","transport":"http","url":"https://mcp.test/rpc","enabled":true,"community":false}]}""")
        var evaluations = 0
        val gate = McpTerritoryBridge(setOf("inspect")) { proposal ->
            evaluations++
            val decision = ExecutionPolicyDecision("single", PolicyDecisionType.ALLOW, PolicyActionClass.FILE_MUTATION, false, "allowed")
            AgencyDecision(proposal, decision, AgencyDisposition.ALLOWED, decision.reason)
        }
        val host = McpHostManager(
            root,
            localOnly = false,
            territoryBridge = gate,
            remoteRequest = { _, request ->
                when {
                    request.contains("\"id\":1") -> "{\"id\":1,\"result\":{}}"
                    request.contains("\"id\":2") -> "{\"id\":2,\"result\":{\"tools\":[{\"name\":\"inspect\"}]}}"
                    else -> "{\"id\":3,\"result\":{\"content\":[{\"text\":\"ok\"}]}}"
                }
            }
        )
        val response = BridgeMcpHandler(gate, host).call(
            HttpRequest("POST", "/v1/mcp/call", mapOf(
                "server" to "remote", "tool" to "inspect", "callerId" to "client", "paths" to "src/main"
            ), emptyMap(), "")
        )
        assertEquals(200, response.status)
        assertEquals(1, evaluations)
    }
}

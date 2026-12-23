/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.integration

import atropos.core.security.SecretSinkKind
import atropos.core.security.SecretSinkMatrix
import atropos.core.verification.charter.Charter
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.json.JSONObject

@Charter(
    id = "CH-mcp-conversation-01",
    guards = ["SD12-AF-02"],
    statement = "If a server is called healthy, then it accepted the greeting that real servers ask for and listed its tools.",
    hit = "A server as strict as the official library is greeted, listed and called, over its input and output and over http.",
    miss = "A server that refused the greeting, never answered or failed at the tool is reported as healthy or its error as a result.",
    reviewBy = "2027-06-23"
)
class McpServerConversationTest {
    private val root: Path = Files.createTempDirectory("mcp-conversation")
    private val greeted = """{"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-06-18","capabilities":{}}}"""
    private val offered = """{"jsonrpc":"2.0","id":2,"result":{"tools":[
        {"name":"first","description":"Takes [one] thing","inputSchema":{"properties":{"name":{"type":"string"}},"required":["name"]}},
        {"name":"inspect","description":"Looks around"}]}}""".replace(Regex("\\n\\s*"), "")
    private val said = """{"jsonrpc":"2.0","id":3,"result":{"content":[{"type":"text","text":"a \"quoted\"\tline"},{"type":"text","text":"and another"}]}}"""

    /** A server that, like the official library, refuses a greeting without version, abilities and name. */
    private fun server(start: String = "", greeting: String = greeted, tools: String = offered, answer: String = said): McpHostManager {
        listOf(greeting, tools, answer).forEachIndexed { index, text -> Files.writeString(root.resolve("answer${index + 1}"), text + "\n") }
        Files.writeString(
            root.resolve("server.sh"),
            """
            #!/bin/sh
            $start
            while IFS= read -r line; do
              printf '%s\n' "${'$'}line" >> heard
              case "${'$'}line" in
                *'"id":1,'*protocolVersion*capabilities*clientInfo*) cat answer1 ;;
                *'"id":1,'*) printf '%s\n' '{"jsonrpc":"2.0","id":1,"error":{"code":-32602,"message":"Invalid request parameters"}}' ;;
                *'"id":2,'*) cat answer2 ;;
                *'"id":3,'*) cat answer3 ;;
              esac
            done
            """.trimIndent()
        )
        Files.writeString(
            root.resolve("mcp.json"),
            """{"servers":[{"name":"local","command":"sh","args":["server.sh"],"env":{"NOTE":"from the entry"},"enabled":true,"community":false}]}"""
        )
        return McpHostManager(root)
    }

    private fun heard(): List<JSONObject> = Files.readAllLines(root.resolve("heard")).map(::JSONObject)

    @Test
    fun `a server that greets back and lists its tools is healthy`() {
        val status = server().statuses().single()
        assertEquals(McpHealth.HEALTHY, status.health, status.reason)
        assertContains(status.reason, "2 tools")
        assertEquals(listOf("initialize", "notifications/initialized", "tools/list"), heard().map { it.getString("method") })
    }

    @Test
    fun `a refusal, a missing result and a server that is gone are not health`() {
        val refused = """{"jsonrpc":"2.0","id":1,"error":{"code":-32602,"message":"Unsupported protocol version"}}"""
        val status = server(greeting = refused).statuses().single()
        assertEquals(McpHealth.UNHEALTHY, status.health)
        assertContains(status.reason, "Unsupported protocol version")
        assertEquals(McpHealth.UNHEALTHY, server(greeting = """{"id":1}""").statuses().single().health)
        assertEquals(McpHealth.UNHEALTHY, server(start = "exit 0").statuses().single().health)
        assertEquals(McpHealth.DEGRADED, server(tools = """{"id":2,"result":{"tools":[]}}""").statuses().single().health)
    }

    @Test
    fun `what a server says beside the point does not disturb it`() {
        val chatter = """
            awk 'BEGIN { for (i = 0; i < 20000; i++) print "log line " i }' >&2
            echo 'Starting up'
            echo '{"jsonrpc":"2.0","id":1,"method":"ping"}'
        """.trimIndent().replace("\n", "; ")
        val status = server(start = chatter).statuses().single()
        assertEquals(McpHealth.HEALTHY, status.health, status.reason)
    }

    @Test
    fun `a tool is called with its arguments and its words come back unchanged`() {
        val result = server().callTool("local", "inspect", "{\n  \"topic\": \"line\\nbreak\"\n}")
        assertEquals("a \"quoted\"\tline\nand another", result.text)
        assertContains(result.response, "\"id\":3")
        assertEquals(result.response, Files.readString(result.evidence.path!!).trim())
        val call = heard().last().getJSONObject("params")
        assertEquals("inspect", call.getString("name"))
        assertEquals("line\nbreak", call.getJSONObject("arguments").getString("topic"))
    }

    @Test
    fun `a tool that reports its own failure has not answered`() {
        val failed = """{"jsonrpc":"2.0","id":3,"result":{"isError":true,"content":[{"type":"text","text":"no such note"}]}}"""
        val failure = assertFailsWith<IllegalStateException> { server(answer = failed).callTool("local", "inspect") }
        assertContains(failure.message.orEmpty(), "no such note")
        assertFalse(Files.exists(root.resolve(".atropos/mcp/evidence")))
    }

    @Test
    fun `a tool beyond the budget is refused before it is called`() {
        val failure = assertFailsWith<IllegalArgumentException> {
            server().callTool("local", "inspect", toolBudget = McpToolBudget(maxTools = 1))
        }
        assertContains(failure.message.orEmpty(), "not advertised within the configured tool budget")
        assertTrue(heard().none { it.getString("method") == "tools/call" })
    }

    @Test
    fun `a server gets the variables its entry names`() {
        server(start = "printf '%s' \"\$NOTE\" > note").statuses()
        assertEquals("from the entry", Files.readString(root.resolve("note")))
    }

    @Test
    fun `no server is left running`() {
        server(start = "echo \$\$ >> pids").callTool("local", "inspect")
        val pids = Files.readAllLines(root.resolve("pids"))
        assertEquals(2, pids.size)
        assertTrue(pids.none { pid -> ProcessHandle.of(pid.toLong()).map { it.isAlive }.orElse(false) }, "$pids")
    }

    @Test
    fun `a server elsewhere gets its session number back every time`() {
        val sessions = mutableListOf<String?>()
        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        http.createContext("/mcp") { exchange ->
            val asked = JSONObject(exchange.requestBody.readBytes().toString(Charsets.UTF_8))
            val session = exchange.requestHeaders.getFirst("Mcp-Session-Id")
            sessions += session
            val greeting = asked.getString("method") == "initialize"
            val body = when (asked.optInt("id")) {
                1 -> greeted
                2 -> offered
                3 -> said
                else -> ""
            }
            if (greeting) exchange.responseHeaders.add("Mcp-Session-Id", "visit-${sessions.size}")
            val known = greeting || session?.startsWith("visit-") == true
            val sent = (if (body.isEmpty()) "" else "event: message\r\ndata: $body\r\n\r\n").toByteArray()
            exchange.sendResponseHeaders(if (!known) 400 else if (sent.isEmpty()) 202 else 200, if (sent.isEmpty()) -1 else sent.size.toLong())
            exchange.responseBody.use { if (sent.isNotEmpty()) it.write(sent) }
        }
        http.start()
        SecretSinkMatrix.setPermitted(SecretSinkKind.EGRESS_URL, true)
        try {
            Files.writeString(
                root.resolve("mcp.json"),
                """{"mcpServers":{"remote":{"url":"http://127.0.0.1:${http.address.port}/mcp","enabled":true,"community":false}}}"""
            )
            val result = McpHostManager(root, localOnly = false).callTool("remote", "inspect")
            assertContains(result.text, "and another")
            assertEquals(listOf(null, "visit-1", "visit-1", null, "visit-4", "visit-4", "visit-4"), sessions)
        } finally {
            SecretSinkMatrix.resetDefaults()
            http.stop(0)
        }
    }
}

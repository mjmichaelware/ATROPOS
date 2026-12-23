/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.integration

import org.json.JSONObject

/** Carries one message to an MCP server. For a request it brings back what the server says next. */
internal fun interface McpWire {
    fun send(message: String, wantsAnswer: Boolean): Sequence<String>
}

/**
 * What is said to an MCP server, in the order the protocol asks for: a greeting and its answer, the
 * list of tools, then at most one call. An answer that carries an error is a refusal, never a sign
 * of health.
 */
internal class McpDialogue(private val wire: McpWire) {
    private class Answer(val raw: String, val json: JSONObject)

    fun tools(): List<McpToolDescriptor> {
        request(1, "initialize", GREETING)
        wire.send("""{"jsonrpc":"2.0","method":"notifications/initialized"}""", false)
        val listed = request(2, "tools/list", "{}").json.getJSONObject("result").optJSONArray("tools")
            ?: error("MCP tools/list answered without a list of tools")
        return (0 until listed.length()).map(listed::getJSONObject)
            .map { McpToolDescriptor(it.getString("name"), it.optString("description")) }
    }

    /** The server's answer as it arrived. A tool that reports its own failure has not answered. */
    fun call(tool: String, arguments: String): String {
        val answer = request(3, "tools/call", """{"name":${JSONObject.quote(tool)},"arguments":${JSONObject(arguments)}}""")
        check(!answer.json.getJSONObject("result").optBoolean("isError")) { "MCP tool '$tool' failed: ${words(answer.raw)}" }
        return answer.raw
    }

    private fun request(id: Int, method: String, params: String): Answer {
        val answer = wire.send("""{"jsonrpc":"2.0","id":$id,"method":"$method","params":$params}""", true)
            .mapNotNull { raw -> runCatching { Answer(raw, JSONObject(raw)) }.getOrNull() }
            .firstOrNull { !it.json.has("method") && it.json.optInt("id", -1) == id }
            ?: error("MCP $method got no answer")
        answer.json.optJSONObject("error")?.let { error("MCP $method was refused: ${it.optString("message")}") }
        check(answer.json.optJSONObject("result") != null) { "MCP $method was answered without a result" }
        return answer
    }

    companion object {
        /** Servers refuse a greeting that leaves out any of these three. */
        private const val GREETING =
            """{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"atropos","version":"1.0.0"}}"""

        /** The words in a tool's answer, without the envelope they came in. */
        fun words(answer: String): String {
            val content = JSONObject(answer).optJSONObject("result")?.optJSONArray("content") ?: return ""
            return (0 until content.length()).mapNotNull { content.optJSONObject(it)?.optString("text") }
                .filter(String::isNotEmpty).joinToString("\n")
        }
    }
}

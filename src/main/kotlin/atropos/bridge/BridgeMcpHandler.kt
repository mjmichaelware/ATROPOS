/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.bridge

import atropos.core.integration.InboundSource
import atropos.core.integration.McpHostManager
import atropos.core.integration.McpTerritoryBridge
import atropos.bridge.http.HttpResponse
import atropos.bridge.http.JsonWriter
import atropos.core.security.RedactionFilter

internal class BridgeMcpHandler(
    private val mcpBridge: McpTerritoryBridge = McpTerritoryBridge(
        setOf("inspect", "verify", "convert_to_markdown")
    ),
    private val host: McpHostManager? = null,
    private val redactionFilter: RedactionFilter = RedactionFilter()
) {
    private val delegate = BridgeInboundToolHandler(InboundSource.MCP, mcpBridge::judge, "MCP")

    fun judge(request: atropos.bridge.http.HttpRequest): atropos.bridge.http.HttpResponse = delegate.judge(request)

    fun call(request: atropos.bridge.http.HttpRequest): HttpResponse {
        val manager = host ?: return HttpResponse.refusal(
            501,
            "mcp-host-not-wired",
            "This bridge build has no MCP host bound.",
            "Start the engine normally so the local mcp.json host is attached."
        )
        val server = value(request, "server").trim()
        val tool = value(request, "tool").trim()
        if (server.isBlank() || tool.isBlank()) {
            return HttpResponse.badRequest(
                "MCP call needs 'server' and 'tool'.",
                "POST /v1/mcp/call?server=<name>&tool=<tool>&callerId=<id>&paths=<path>&arguments=<json>"
            )
        }
        val callerId = value(request, "callerId").trim()
        val paths = value(request, "paths")
            .split(',')
            .map(String::trim)
            .filter(String::isNotBlank)
        if (callerId.isBlank() || paths.isEmpty()) {
            return HttpResponse.badRequest(
                "MCP call needs 'callerId' and a comma-separated 'paths' territory.",
                "POST /v1/mcp/call?server=<name>&tool=<tool>&callerId=<id>&paths=<path>"
            )
        }
        if (callerId == McpHostManager.OWNER) {
            return HttpResponse.refusal(
                403, "reserved-caller", "'$callerId' names the person at this machine, not a client of the bridge.", "Use a callerId of your own."
            )
        }
        // The bound host owns the execution admission for /call.  Judging here
        // as well would evaluate one request twice and create a bridge-local
        // policy path beside McpHostManager.  `/v1/mcp/judge` remains the
        // explicit read-only preflight endpoint; execution crosses the host's
        // single McpTerritoryBridge immediately before process/HTTP start.
        return runCatching {
            val result = manager.callTool(
                serverName = server,
                toolName = tool,
                argumentsJson = value(request, "arguments").ifBlank { "{}" },
                callerId = callerId,
                territoryPaths = paths
            )
            HttpResponse.json(
                JsonWriter.obj(
                    "ok" to JsonWriter.bool(true),
                    "server" to JsonWriter.str(server),
                    "tool" to JsonWriter.str(tool),
                    "response" to JsonWriter.str(redactionFilter.redact(result.response)),
                    "evidenceSha256" to JsonWriter.str(result.evidence.sha256.orEmpty()),
                    "evidencePath" to JsonWriter.str(redactionFilter.redact(result.evidence.path?.toString().orEmpty())),
                    "noEvidenceReason" to JsonWriter.str(redactionFilter.redact(result.evidence.noEvidenceReason.orEmpty()))
                )
            )
        }.getOrElse { failure ->
            HttpResponse.refusal(
                403,
                "mcp-call-refused",
                redactionFilter.compact(failure.message ?: "MCP tool call refused"),
                "Check /v1/mcp/status and the local allowlist before retrying."
            )
        }
    }

    fun status(): HttpResponse = host?.let { manager ->
        HttpResponse.json(JsonWriter.arr(manager.statuses().map { status ->
            JsonWriter.obj(
                "name" to JsonWriter.str(status.server.name),
                "transport" to JsonWriter.str(status.server.transport),
                "health" to JsonWriter.str(status.health.name.lowercase()),
                "reason" to JsonWriter.str(redactionFilter.redact(status.reason))
            )
        }))
    } ?: HttpResponse.refusal(
        501,
        "mcp-host-not-wired",
        "This bridge build has no MCP host bound.",
        "Start the engine normally so the local mcp.json host is attached."
    )

    private fun value(request: atropos.bridge.http.HttpRequest, key: String): String =
        request.query[key]?.takeIf(String::isNotBlank)
            ?: request.body.split('&')
                .firstOrNull { it.substringBefore('=') == key }
                ?.substringAfter('=', "")
            ?: ""
}

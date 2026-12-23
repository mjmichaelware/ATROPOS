package atropos.core.integration

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicReference
import atropos.core.policy.ActionActor
import atropos.core.policy.AgencyDisposition
import atropos.core.policy.BoundedAgencyGate
import atropos.core.policy.BoundedProcessRunner
import atropos.core.policy.SecretEnvironment
import atropos.core.policy.TypedToolExecutor
import atropos.core.security.DefaultSecretSource
import atropos.core.security.RedactionFilter
import atropos.core.security.SecretSource
import atropos.core.security.SecretSinkKind
import atropos.core.security.SecretSinkMatrix

/** DEGRADED: it answers, but has no tool to offer. */
enum class McpHealth { HEALTHY, DEGRADED, UNHEALTHY, UNTESTED }

data class McpServerConfig(
    val name: String,
    val transport: String,
    val command: String?,
    val args: List<String>,
    val enabled: Boolean,
    val community: Boolean,
    val url: String? = null,
    val environment: Map<String, String> = emptyMap(),
    val headers: Map<String, String> = emptyMap(),
    /** The tools of this server that may be called, by the names it gives them. */
    val tools: Set<String> = emptySet()
) {
    val remote: Boolean get() = transport.lowercase() in setOf("http", "sse", "streamable-http")
}

data class McpServerStatus(val server: McpServerConfig, val health: McpHealth, val reason: String)

data class McpToolBudget(val maxTools: Int = 32, val maxDescriptionChars: Int = 4_000) { init { require(maxTools > 0 && maxDescriptionChars > 0) } }

data class McpToolDescriptor(val name: String, val description: String = "")

data class McpEvidenceRef(val sha256: String?, val path: Path?, val noEvidenceReason: String?)
/** [text] is what the tool said; [response] is the whole message it came in. */
data class McpToolCallResult(val response: String, val evidence: McpEvidenceRef, val text: String)

/** Local MCP configuration and health owner; execution still crosses InboundToolBridge. */
class McpHostManager(
    private val root: Path,
    private val localOnly: Boolean = true,
    private val allowlist: Set<String> = emptySet(),
    private val probe: ((McpServerConfig) -> McpHealth)? = null,
    /**
     * The CLI is an explicitly local operator surface, so its root territory
     * is the human owner's. Any other caller remains a hierarchy node and
     * must already hold a delegated grant. Both branches still use the same
     * inbound bridge and bounded policy gate.
     */
    private val territoryBridge: McpTerritoryBridge = McpTerritoryBridge(
        setOf("inspect", "verify", "convert_to_markdown"),
        gate = { proposal ->
            val policyProposal = if (proposal.actor.identity == "mcp:$OWNER") proposal.copy(actor = ActionActor.HumanOwner) else proposal
            BoundedAgencyGate().evaluate(policyProposal)
        }
    ),
    private val processRunner: BoundedProcessRunner = BoundedProcessRunner(),
    private val remoteRequest: ((McpServerConfig, String) -> String)? = null,
    private val toolExecutor: TypedToolExecutor = TypedToolExecutor(),
    private val secretSource: SecretSource = DefaultSecretSource.create()
) {
    private val configPath = root.resolve("mcp.json").normalize()
    private val evidenceRoot = root.resolve(".atropos/mcp/evidence").normalize()
    private val healthPath = root.resolve(".atropos/mcp/health.tsv").normalize()
    private val redactionFilter = RedactionFilter()
    private val supervisor = McpHealthProbeSupervisor { server ->
        converse(server, DEFAULT_RESPONSE_BYTES, PROBE_SECONDS) { it.tools() }
    }

    fun load(): List<McpServerConfig> {
        IntegrationRegistry.requireRegistered("mcp")
        if (!Files.isRegularFile(configPath)) return emptyList()
        return McpConfigParser.parse(Files.readString(configPath))
    }

    fun statuses(): List<McpServerStatus> {
        val statuses = load().map { server ->
            when {
            server.name !in allowlist && allowlist.isNotEmpty() -> McpServerStatus(server, McpHealth.UNTESTED, "not in allowlist")
            !server.enabled -> McpServerStatus(server, McpHealth.UNTESTED, "disabled by default; \"enabled\": true in mcp.json switches it on")
            server.community && server.name !in allowlist -> McpServerStatus(server, McpHealth.UNTESTED, "community server requires explicit allowlist, or \"community\": false in mcp.json once you trust it")
            localOnly && server.remote -> McpServerStatus(server, McpHealth.UNTESTED, "remote MCP disabled by localOnly")
            !supportedTransport(server.transport) -> McpServerStatus(server, McpHealth.UNTESTED, "unsupported MCP transport: ${server.transport}")
            probe != null -> McpServerStatus(server, probe.invoke(server), "reported by the given probe")
            else -> supervisor.probeServerHealth(server)
                .let { McpServerStatus(server, it.health, redactionFilter.compact(it.describe())) }
            }
        }
        persistHealth(statuses)
        return statuses
    }

    /**
     * Searches the configured MCP catalog only. This is deliberately not a
     * registry client: search cannot download, install, enable, or probe a
     * server. Local-only mode also hides remote candidates from the result.
     */
    fun search(query: String): List<McpServerConfig> {
        require(query.isNotBlank()) { "MCP search query is required" }
        val gate = territoryBridge.judge(
            InboundToolRequest(InboundSource.MCP, OWNER, "inspect", listOf("."))
        )
        when (gate) {
            is InboundGateResult.Refused -> error("MCP search refused by territory bridge: ${gate.reason}")
            is InboundGateResult.Judged -> require(gate.decision.disposition == AgencyDisposition.ALLOWED) {
                "MCP search refused by policy: ${gate.decision.reason}"
            }
        }
        val needle = query.trim().lowercase()
        return load().asSequence()
            .filter { server ->
                (server.name.lowercase().contains(needle) || server.transport.lowercase().contains(needle)) &&
                    !(localOnly && server.remote) &&
                    (allowlist.isEmpty() && !server.community || server.name in allowlist)
            }
            .toList()
    }

    /** Persists labels and probe state only; command arguments and secrets never enter this file. */
    private fun persistHealth(statuses: List<McpServerStatus>) {
        val absoluteRoot = root.toAbsolutePath().normalize()
        require(healthPath.toAbsolutePath().normalize().startsWith(absoluteRoot)) {
            "MCP health state escaped repository"
        }
        Files.createDirectories(healthPath.parent)
        val body = statuses.joinToString("\n", postfix = "\n") {
            "${it.server.name.replace('\t', '_').replace('\n', '_')}\t${it.health.name}\t${it.reason.replace('\t', ' ').replace('\n', ' ')}"
        }
        Files.writeString(healthPath, body)
    }

    fun boundedTools(tools: List<McpToolDescriptor>, budget: McpToolBudget = McpToolBudget()): List<McpToolDescriptor> =
        tools.asSequence().take(budget.maxTools).map { it.copy(description = it.description.take(budget.maxDescriptionChars)) }.toList()

    /** Human-readable declaration of the default injection budget for doctor/status surfaces. */
    fun budgetSummary(): String {
        val budget = McpToolBudget()
        return "max_tools=${budget.maxTools} max_description_chars=${budget.maxDescriptionChars}"
    }

    /** Executes one allowlisted local stdio tool and persists its result evidence. */
    fun callTool(
        serverName: String,
        toolName: String,
        argumentsJson: String = "{}",
        maxResponseBytes: Int = DEFAULT_RESPONSE_BYTES,
        callerId: String = OWNER,
        territoryPaths: List<String> = listOf("."),
        toolBudget: McpToolBudget = McpToolBudget(),
        timeoutSeconds: Long = CALL_SECONDS
    ): McpToolCallResult {
        require(serverName.isNotBlank() && toolName.isNotBlank()) { "MCP server and tool are required" }
        val boundedArguments = McpConfigParser.requireJsonObject(argumentsJson)
        require(boundedArguments.length <= 32 * 1024) { "MCP tool arguments exceed the bounded request size" }
        require(maxResponseBytes in 1..MAX_RESPONSE_BYTES) { "MCP response limit is outside the bounded range" }
        val configured = load().firstOrNull { it.name == serverName }
        val gate = territoryBridge.judge(
            InboundToolRequest(InboundSource.MCP, callerId, toolName, territoryPaths),
            named = configured?.tools.orEmpty()
        )
        val judged = when (gate) {
            is InboundGateResult.Refused -> error(
                "MCP tool refused by territory bridge: ${gate.reason}; a server's entry in mcp.json allows its tools by name, as in \"tools\": [\"$toolName\"]"
            )
            is InboundGateResult.Judged -> gate
        }
        require(judged.decision.disposition == AgencyDisposition.ALLOWED) {
            "MCP tool refused by policy: ${judged.decision.reason}"
        }
        val server = configured ?: error("MCP server is not configured: $serverName")
        require(supportedTransport(server.transport)) { "unsupported MCP transport: ${server.transport}" }
        require(!isMemoryAuthorityMutation(server, toolName, territoryPaths)) {
            "memory MCP cannot write SourceAuthority or governance ledger paths"
        }
        require(server.enabled) { "MCP server is disabled: $serverName" }
        require(server.name in allowlist || (!server.community && allowlist.isEmpty())) {
            "MCP server is not allowlisted: $serverName"
        }
        require(!localOnly || !server.remote) { "remote MCP disabled by localOnly" }
        val health = statuses().firstOrNull { it.server.name == serverName }
            ?: error("MCP server status is unavailable: $serverName")
        require(health.health == McpHealth.HEALTHY) {
            "MCP server is not healthy: $serverName (${health.reason})"
        }
        val execution = toolExecutor.execute(judged.decision) {
            converse(server, maxResponseBytes, ExtensibleMcpLifecycleGovernor.clampTimeout(timeoutSeconds)) { dialogue ->
                requireToolWithinBudget(dialogue.tools(), toolName, toolBudget)
                dialogue.call(toolName, boundedArguments)
            }
        }
        require(execution.executed) {
            execution.refusalReason ?: "MCP tool execution was not authorized"
        }
        val rawResponse = execution.output
            ?: error("MCP tool execution returned no response")
        val safeResponse = redactionFilter.redact(rawResponse)
        val text = redactionFilter.redact(McpDialogue.words(rawResponse))
        return McpToolCallResult(safeResponse, recordToolResult(serverName, toolName, safeResponse), text)
    }

    /** Talks to [server] for at most [seconds], and leaves no process behind. */
    private fun <T> converse(server: McpServerConfig, maxResponseBytes: Int, seconds: Long, talk: (McpDialogue) -> T): T {
        val process = if (server.remote) null else {
            val command = server.command ?: error("MCP server has no stdio command: ${server.name}")
            processRunner.start(
                listOf(command) + server.args,
                root,
                environment = runtimeEnvironment(server),
                // A server gets the keys its own entry asks for, not every key this engine holds.
                removeEnvironmentKeys = SecretEnvironment.keys()
            )
        }
        val wire = if (process == null) remoteWire(server, maxResponseBytes) else McpStdioWire(process, maxResponseBytes)
        val worker = Executors.newSingleThreadExecutor()
        return try {
            worker.submit(Callable { talk(McpDialogue(wire)) }).get(seconds, TimeUnit.SECONDS)
        } catch (failure: ExecutionException) {
            throw failure.cause ?: failure
        } catch (_: TimeoutException) {
            error("MCP server ${server.name} did not answer within $seconds seconds")
        } finally {
            if (process != null) {
                process.destroyForcibly()
                process.waitFor(1, TimeUnit.SECONDS)
            }
            worker.shutdownNow()
        }
    }

    /** A server elsewhere hands out a session number with its first answer and expects it back every time. */
    private fun remoteWire(server: McpServerConfig, maxResponseBytes: Int): McpWire {
        val session = AtomicReference<String?>()
        return McpWire { message, _ -> remoteExchange(server, message, maxResponseBytes, session).asSequence() }
    }

    fun recordToolResult(server: String, tool: String, result: String, evidenceAvailable: Boolean = true): McpEvidenceRef {
        if (!evidenceAvailable) return McpEvidenceRef(null, null, "tool result declared no durable evidence")
        val safeResult = redactionFilter.redact(result)
        val hash = sha256("$server\n$tool\n$safeResult")
        require(evidenceRoot.startsWith(root.toAbsolutePath().normalize())) { "MCP evidence escaped repository" }
        Files.createDirectories(evidenceRoot)
        val path = evidenceRoot.resolve("$hash.txt")
        val temp = Files.createTempFile(evidenceRoot, "mcp-", ".tmp")
        Files.writeString(temp, safeResult)
        try { Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE) }
        catch (_: Exception) { Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING) }
        return McpEvidenceRef(hash, path, null)
    }

    /** Applies the single MCP injection budget before any tools/call is sent. */
    private fun requireToolWithinBudget(offered: List<McpToolDescriptor>, toolName: String, budget: McpToolBudget) {
        require(boundedTools(offered, budget).any { it.name == toolName }) {
            "MCP tool '$toolName' is not advertised within the configured tool budget"
        }
    }

    private fun isMemoryAuthorityMutation(
        server: McpServerConfig,
        operation: String,
        paths: List<String>
    ): Boolean {
        val memoryServer = server.name.lowercase().contains("memory")
        val mutation = operation.lowercase() in setOf("write", "append", "update", "replace", "delete", "create", "set")
        val authorityPath = paths.any { path ->
            val normalized = path.lowercase().replace('\\', '/')
            normalized.contains("sourceauthority") || normalized.contains("source-authority") ||
                normalized.contains("governance") || normalized.contains("ledger")
        }
        return memoryServer && mutation && authorityPath
    }

    private fun supportedTransport(transport: String): Boolean =
        transport.lowercase() in setOf("stdio", "http", "sse", "streamable-http")

    private fun runtimeEnvironment(server: McpServerConfig): Map<String, String> =
        resolveSecretSafeMap(server.environment)

    private fun runtimeHeaders(server: McpServerConfig): Map<String, String> =
        resolveSecretSafeMap(server.headers)

    private fun resolveSecretSafeMap(values: Map<String, String>): Map<String, String> =
        values.mapValues { (name, value) ->
            val reference = ENV_REFERENCE.matchEntire(value)?.groupValues?.getOrNull(1)
            if (reference != null) {
                secretSource.lookup(reference).value
                    ?: error("MCP environment reference is not configured: $reference")
            } else {
                require(!SECRET_ENV_NAME.containsMatchIn(name)) {
                    "MCP secret environment '$name' must use an environment or vault reference"
                }
                value
            }
        }

    private fun remoteExchange(
        server: McpServerConfig,
        body: String,
        maxResponseBytes: Int,
        session: AtomicReference<String?>
    ): List<String> {
        // Validate/resolve headers before either the real HTTP owner or an
        // injected deterministic transport is allowed to observe a request.
        runtimeHeaders(server)
        val raw = remoteRequest?.invoke(server, body) ?: postRemote(server, body, session)
        require(raw.toByteArray(StandardCharsets.UTF_8).size <= maxResponseBytes) {
            "MCP HTTP response exceeds the bounded response size"
        }
        return normalizeRemoteResponse(raw)
    }

    /** HTTP servers may wrap each message in a `data:` frame. A plain answer is one message. */
    private fun normalizeRemoteResponse(raw: String): List<String> {
        val frames = raw.lineSequence()
            .map(String::trim)
            .filter { it.startsWith("data:") }
            .map { it.removePrefix("data:").trim() }
            .filter(String::isNotBlank)
            .toList()
        return frames.ifEmpty { listOf(raw) }
    }

    private fun postRemote(server: McpServerConfig, body: String, session: AtomicReference<String?>): String {
        val url = server.url?.trim()?.takeIf { it.isNotBlank() }
            ?: error("MCP remote server has no url: ${server.name}")
        require(url.startsWith("https://") || url.startsWith("http://")) {
            "MCP remote url must use http or https: ${server.name}"
        }
        check(SecretSinkMatrix.isEgressPermitted(SecretSinkKind.EGRESS_URL)) {
            "MCP remote request refused: SecretSinkMatrix does not permit network egress; ${SecretSinkMatrix.HOW_TO_CONNECT}"
        }
        val admission = territoryBridge.judge(
            InboundToolRequest(InboundSource.MCP, OWNER, "inspect", listOf("."))
        )
        when (admission) {
            is InboundGateResult.Refused -> error("MCP remote request refused by territory bridge: ${admission.reason}")
            is InboundGateResult.Judged -> require(admission.decision.disposition == AgencyDisposition.ALLOWED) {
                "MCP remote request refused by policy: ${admission.decision.reason}"
            }
        }
        val request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(5))
            .header("Content-Type", "application/json").header("Accept", "application/json, text/event-stream")
            .apply {
                runtimeHeaders(server).forEach { (name, value) ->
                    require(name.matches(HEADER_NAME)) { "MCP header name is invalid: $name" }
                    require(name.lowercase() !in FORBIDDEN_HEADERS) { "MCP header cannot override transport framing: $name" }
                    header(name, value)
                }
                session.get()?.let { header(SESSION_HEADER, it) }
            }.POST(HttpRequest.BodyPublishers.ofString(body)).build()
        val response = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
            .followRedirects(HttpClient.Redirect.NEVER).build().send(request, HttpResponse.BodyHandlers.ofInputStream())
        require(response.statusCode() in 200..299) {
            "MCP HTTP request failed status=${response.statusCode()} server=${server.name}"
        }
        response.headers().firstValue(SESSION_HEADER).ifPresent { session.set(it) }
        return response.body().use { input ->
            val bytes = input.readNBytes(DEFAULT_REMOTE_RESPONSE_BYTES + 1)
            require(bytes.size <= DEFAULT_REMOTE_RESPONSE_BYTES) {
                "MCP HTTP response exceeds the bounded response size"
            }
            String(bytes, StandardCharsets.UTF_8)
        }
    }

    companion object {
        /** How the person at this machine is named. Nobody who calls from outside may use it. */
        const val OWNER = "mcp-cli"

        /** The list of tools alone can take a hundred thousand characters. */
        private const val DEFAULT_RESPONSE_BYTES = 1024 * 1024
        private const val DEFAULT_REMOTE_RESPONSE_BYTES = 16 * 1024 * 1024
        private const val MAX_RESPONSE_BYTES = DEFAULT_REMOTE_RESPONSE_BYTES
        private const val PROBE_SECONDS = 5L
        private const val CALL_SECONDS = 15L
        private const val SESSION_HEADER = "Mcp-Session-Id"
        private val ENV_REFERENCE = Regex("\\$\\{([A-Za-z_][A-Za-z0-9_]*)}")
        private val SECRET_ENV_NAME = Regex("(?i)(key|token|secret|password|credential|authorization)")
        private val HEADER_NAME = Regex("[!#$%&'*+.^_`|~0-9A-Za-z-]+")
        private val FORBIDDEN_HEADERS = setOf("host", "content-length", "transfer-encoding")

        private fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(StandardCharsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }
}

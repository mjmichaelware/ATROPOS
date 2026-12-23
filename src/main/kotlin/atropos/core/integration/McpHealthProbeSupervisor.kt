/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.integration

/** What one look at a server showed. Without an answer there is no tool to count and [errorDetail] says why. */
data class McpHealthStatus(
    val serverId: String,
    val health: McpHealth,
    val latencyMs: Long,
    val activeToolCount: Int,
    val errorDetail: String?
) {
    fun describe(): String = errorDetail ?: "answered in $latencyMs ms, $activeToolCount tools"
}

/** ADD-MCP-001: a server is as healthy as its answer to the greeting and the question which tools it has. */
class McpHealthProbeSupervisor(private val ask: (McpServerConfig) -> List<McpToolDescriptor>) {
    fun probeServerHealth(config: McpServerConfig): McpHealthStatus {
        val started = System.nanoTime()
        val tools = runCatching { ask(config) }
        val health = when {
            tools.isFailure -> McpHealth.UNHEALTHY
            tools.getOrThrow().isEmpty() -> McpHealth.DEGRADED
            else -> McpHealth.HEALTHY
        }
        return McpHealthStatus(
            serverId = config.name,
            health = health,
            latencyMs = (System.nanoTime() - started) / 1_000_000,
            activeToolCount = tools.getOrNull()?.size ?: 0,
            errorDetail = tools.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName }
        )
    }
}

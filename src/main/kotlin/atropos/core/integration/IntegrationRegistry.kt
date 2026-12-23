/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.integration

/** One read-only catalog for first-party integration ownership and transport. */
data class IntegrationDescriptor(
    val id: String,
    val transport: String,
    val enabledByDefault: Boolean,
    val capabilities: List<String>,
    /** The addresses that belong to it. Without one, no address does. */
    val hosts: List<String> = emptyList()
)

object IntegrationRegistry {
    private val descriptors = listOf(
        IntegrationDescriptor("github", "https", true, listOf("issues", "pull_requests", "checks"), listOf("api.github.com", "github.com")),
        IntegrationDescriptor("mcp", "stdio_or_http", true, listOf("tools", "evidence", "allowlist")),
        IntegrationDescriptor("filesystem", "stdio_or_http", true, listOf("workspace_read", "workspace_write", "sandbox")),
        IntegrationDescriptor("git-local", "process", true, listOf("status", "diff", "worktree")),
        IntegrationDescriptor("sentry", "https", true, listOf("issues", "stack_frames", "repair_proposals"), listOf("sentry.io"))
    )

    fun all(): List<IntegrationDescriptor> = descriptors

    /** Whether [host] is an address of the integration [id], or lies below one. */
    fun owns(id: String?, host: String): Boolean {
        val named = host.lowercase()
        return descriptors.any { it.id == id && it.hosts.any { own -> named == own || named.endsWith(".$own") } }
    }

    fun requireRegistered(id: String): IntegrationDescriptor = descriptors.firstOrNull { it.id == id }
        ?: error("integration is not registered: $id")
}

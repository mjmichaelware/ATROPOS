/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.config

import atropos.core.AtroposRepoRootLocator
import java.io.File
import java.nio.file.Path

/**
 * Authoritative Unified Configuration Matrix for ATROPOS (atropos.config.json).
 * Maps global settings matrix across supported CLI capabilities
 * to deterministic runtime options with safe defaults and validation.
 */
class AtroposUnifiedConfig(
    val values: MutableMap<String, String> = defaultValues().toMutableMap()
) {
    val hierarchicalEngine: HierarchicalWorkspaceSettingsEngine by lazy { HierarchicalWorkspaceSettingsEngine() }
    companion object {
        val ALLOWED_OPTIONS: Map<String, List<String>> = linkedMapOf(
            "Agent_Mode" to listOf("autonomous", "supervised", "plan-only"),
            "Animation_Speed" to listOf("instant", "fast", "medium", "off"),
            "Artifact_Review" to listOf("auto-accept", "ask-review", "strict-gate"),
            "Color_Scheme" to listOf("atropos-dark", "electric-blue", "amber-crt", "solarized", "terminal"),
            "Conversation_Grouping" to listOf("by-project", "by-date", "flat"),
            "Copy_on_Select" to listOf("on", "off"),
            "Editor" to listOf("auto (\$EDITOR)", "auto", "vim", "nano", "custom"),
            "Editor_Mode" to listOf("inline", "modal", "split-view"),
            "Enable_Telemetry" to listOf("on", "off", "local-only"),
            "Non-Workspace_Access" to listOf("blocked", "prompt", "allowed"),
            "Notifications" to listOf("terminal-bell", "os-toast", "off"),
            "Queued_Messages" to listOf("queue", "interrupt", "discard"),
            "Rendering_Mode" to listOf("native-terminal", "alternate-screen", "headless"),
            "Sandbox_Mode" to listOf("ephemeral-vfs", "chroot", "off"),
            "Show_Active_Tasks" to listOf("on", "off"),
            "Show_Feedback_Survey" to listOf("on", "off"),
            "Show_Tips" to listOf("on", "off", "unread-only"),
            "Tool_Permission" to listOf("confirm-all", "bounded-auto", "always-proceed", "strict"),
            "Use_AI_Credits" to listOf("off", "emergency-only", "unlimited"),
            "Verbosity" to listOf("L1-compact", "L2-standard", "L3-detailed", "L4-internal"),
            "Auto-Lint" to listOf("on", "off"),
            "Auto-Test_Gating" to listOf("on", "off"),
            "Max_Context_Tokens" to listOf("8k", "16k", "32k", "64k", "128k", "max"),
            "Model_Fallback_Cascade" to listOf("on", "off"),
            "Map_Tokens_To_Cost" to listOf("on", "off"),
            "Auto_Commit_With_Ai_Messages" to listOf("on", "off"),
            "Git_Repo_Map_Refresh" to listOf("auto", "manual", "off"),
            "Syntax_Highlight_Theme" to listOf("atropos-dark", "nord", "monokai", "solarized", "github"),
            "Dark_Light_Mode" to listOf("dark", "light", "system"),
            "Lint_On_Edit" to listOf("on", "off"),
            "Test_On_Edit" to listOf("on", "off"),
            "Auto_Approve_Read" to listOf("on", "off"),
            "Auto_Approve_Write" to listOf("off", "bounded", "on"),
            "Max_Thinking_Tokens" to listOf("4k", "8k", "16k", "32k", "max"),
            "Theme_Color" to listOf("electric-blue", "amber-crt", "emerald", "violet", "default"),
            "Context_Window_Limit" to listOf("8k", "16k", "32k", "64k", "128k", "max"),
            "Autocomplete_Delay" to listOf("instant", "50ms", "150ms", "300ms"),
            "Context_Retention_Depth" to listOf("shallow", "standard", "deep", "exhaustive"),
            "Model_Temperature" to listOf("0.0", "0.2", "0.5", "0.7", "1.0"),
            "Workspace_Isolation_Level" to listOf("strict", "standard", "lenient"),
            "Sandbox_Timeout" to listOf("30s", "60s", "300s", "900s"),
            "Tool_Confirmation_Threshold" to listOf("all", "mutating-only", "dangerous-only", "none")
        )

        /** Settings something in the engine reads. The others are stored and shown, and change nothing yet. */
        val OBEYED: Set<String> = setOf("Agent_Mode", "Animation_Speed", "Tool_Permission")

        fun defaultValues(): Map<String, String> = linkedMapOf(
            "Agent_Mode" to "supervised",
            "Animation_Speed" to "fast",
            "Artifact_Review" to "ask-review",
            "Color_Scheme" to "atropos-dark",
            "Conversation_Grouping" to "by-project",
            "Copy_on_Select" to "on",
            "Editor" to "auto (\$EDITOR)",
            "Editor_Mode" to "inline",
            "Enable_Telemetry" to "local-only",
            "Non-Workspace_Access" to "prompt",
            "Notifications" to "terminal-bell",
            "Queued_Messages" to "queue",
            "Rendering_Mode" to "native-terminal",
            "Sandbox_Mode" to "ephemeral-vfs",
            "Show_Active_Tasks" to "on",
            "Show_Feedback_Survey" to "off",
            "Show_Tips" to "unread-only",
            "Tool_Permission" to "bounded-auto",
            "Use_AI_Credits" to "off",
            "Verbosity" to "L2-standard",
            "Auto-Lint" to "on",
            "Auto-Test_Gating" to "on",
            "Max_Context_Tokens" to "64k",
            "Model_Fallback_Cascade" to "on",
            "Map_Tokens_To_Cost" to "on",
            "Auto_Commit_With_Ai_Messages" to "off",
            "Git_Repo_Map_Refresh" to "auto",
            "Syntax_Highlight_Theme" to "atropos-dark",
            "Dark_Light_Mode" to "dark",
            "Lint_On_Edit" to "on",
            "Test_On_Edit" to "off",
            "Auto_Approve_Read" to "on",
            "Auto_Approve_Write" to "off",
            "Max_Thinking_Tokens" to "8k",
            "Theme_Color" to "electric-blue",
            "Context_Window_Limit" to "64k",
            "Autocomplete_Delay" to "50ms",
            "Context_Retention_Depth" to "standard",
            "Model_Temperature" to "0.2",
            "Workspace_Isolation_Level" to "strict",
            "Sandbox_Timeout" to "300s",
            "Tool_Confirmation_Threshold" to "mutating-only"
        )

        fun configFile(): File {
            val root = runCatching { AtroposRepoRootLocator.resolve() }.getOrNull()
                ?: Path.of(System.getProperty("user.home")).resolve(".atropos")
            val targetDir = root.resolve(".atropos").toFile()
            if (!targetDir.exists()) targetDir.mkdirs()
            return targetDir.resolve("atropos.config.json")
        }

        fun load(file: File = configFile()): AtroposUnifiedConfig {
            val config = AtroposUnifiedConfig()
            if (!file.exists()) return config
            val text = runCatching { file.readText() }.getOrNull() ?: return config
            for ((key, _) in ALLOWED_OPTIONS) {
                val pattern = Regex("\"$key\"\\s*:\\s*\"([^\"]+)\"")
                pattern.find(text)?.groupValues?.get(1)?.let { config.restore(key, it) }
            }
            return config
        }
    }

    private val memoryLattice by lazy { atropos.core.memory.MemoryLayerLattice() }

    fun get(key: String): String = values[key] ?: defaultValues()[key].orEmpty()

    /** Takes over a stored value. Reading a file changes nothing, so it leaves no change receipt. */
    private fun restore(key: String, value: String) {
        ALLOWED_OPTIONS[key]?.firstOrNull { it.equals(value, ignoreCase = true) }?.let { values[key] = it }
    }

    fun set(key: String, value: String): Boolean {
        val allowed = ALLOWED_OPTIONS[key] ?: return false
        val matched = allowed.firstOrNull { it.equals(value, ignoreCase = true) } ?: return false
        val before = values[key] ?: defaultValues()[key].orEmpty()
        values[key] = matched
        emitEvidenceReceipt("CONFIG_SET", key, before, matched)
        return true
    }

    fun cycleOption(key: String, forward: Boolean = true): String? {
        val allowed = ALLOWED_OPTIONS[key] ?: return null
        val current = get(key)
        val currentIndex = allowed.indexOfFirst { it.equals(current, ignoreCase = true) }.coerceAtLeast(0)
        val nextIndex = if (forward) {
            (currentIndex + 1) % allowed.size
        } else {
            (currentIndex - 1 + allowed.size) % allowed.size
        }
        val nextVal = allowed[nextIndex]
        values[key] = nextVal
        emitEvidenceReceipt("CONFIG_CYCLE", key, current, nextVal)
        return nextVal
    }

    private fun emitEvidenceReceipt(action: String, key: String, before: String, after: String) {
        val timestamp = System.currentTimeMillis()
        val payload = "$timestamp:$action:$key:$before:$after"
        val sha256 = atropos.core.memory.MemoryLayerLattice.sha256(payload)
        val json = "{\"timestamp\":$timestamp,\"sha256\":\"$sha256\",\"action\":\"$action\"," +
            "\"actor\":\"AtroposUnifiedConfig\",\"surface\":\"CLI\",\"before\":\"$before\",\"after\":\"$after\"}"
        memoryLattice.put(
            layer = atropos.core.memory.MemoryLayerLattice.LayerType.EVIDENCE_LAYER,
            key = "config_mutation_$timestamp",
            content = json
        )
    }

    fun save(file: File = configFile()) {
        val sb = StringBuilder("{\n")
        val entries = values.entries.toList()
        for (i in entries.indices) {
            val (k, v) = entries[i]
            val comma = if (i < entries.size - 1) "," else ""
            sb.append("  \"$k\": \"$v\"$comma\n")
        }
        sb.append("}\n")
        runCatching { file.writeText(sb.toString()) }
    }

    fun renderMatrix(width: Int = 80): String {
        val safeWidth = width.coerceAtLeast(60)
        val innerWidth = safeWidth - 4
        val sb = StringBuilder()

        val title = " ATROPOS CLI — Configuration Matrix (atropos.config.json) "
        val remaining = (safeWidth - title.length - 2).coerceAtLeast(2)
        val left = remaining / 2
        val right = remaining - left
        sb.append("╭").append("─".repeat(left)).append(title).append("─".repeat(right)).append("╮\n")

        val nav = "Keyboard: ↑/↓ Navigate  ←/→ Cycle options  enter Select  esc Exit"
        sb.append("│ ").append(nav.padEnd(innerWidth)).append(" │\n")
        sb.append("├").append("─".repeat(safeWidth - 2)).append("┤\n")

        for ((key, value) in values) {
            val keyCol = key.padEnd(28)
            val valCol = value.padEnd(16)
            val options = ALLOWED_OPTIONS[key]?.joinToString("|") ?: ""
            val row = "$keyCol $valCol [$options]"
            val clipped = if (row.length > innerWidth) row.take(innerWidth - 3) + "..." else row
            sb.append("│ ").append(clipped.padEnd(innerWidth)).append(" │\n")
        }

        sb.append("╰").append("─".repeat(safeWidth - 2)).append("╯\n")
        return sb.toString()
    }
}

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.cli.ui

import atropos.cli.ui.design.Role

/**
 * ATOM-UI-022: Token Cost & Provider Limits Peek Surface ($).
 *
 * Implements the compact modal triggered by `$` showing:
 * - Tokens sent in the current session.
 * - Prompt vs completion token split.
 * - What the active provider last reported as left.
 * - The provider's cost mode.
 *
 * What nobody measured is shown as not measured, never as a plausible number.
 */
class CostPeekModalRenderer(
    private val theme: TerminalTheme
) {
    data class CostMetrics(
        val totalTokensUsed: Long? = null,
        val promptTokens: Long? = null,
        val completionTokens: Long? = null,
        val providerName: String? = null,
        val requestsLeft: Int? = null,
        val tokensLeft: Int? = null,
        val costClass: String? = null,
        val estimatedCostUsd: Double? = null
    )

    fun render(facts: SessionFacts, width: Int): List<String> = render(
        CostMetrics(
            promptTokens = facts.sentTokens,
            providerName = facts.provider,
            requestsLeft = facts.requestsLeft,
            tokensLeft = facts.tokensLeft,
            costClass = facts.costMode,
            estimatedCostUsd = facts.costUsd
        ),
        width
    )

    fun render(
        metrics: CostMetrics,
        width: Int = 60
    ): List<String> {
        val safeWidth = width.coerceAtLeast(50)
        val innerWidth = safeWidth - 4
        val lines = mutableListOf<String>()

        // Box Top
        val title = " ATROPOS — Token Usage & Quota Peek ($) "
        lines.add(renderBoxHeader(title, safeWidth))

        // Navigation
        val nav = "Keyboard: enter / esc Close"
        lines.add("│ " + theme.paint(Role.TEXT_MUTED, nav.padEnd(innerWidth)) + " │")
        lines.add("├" + "─".repeat(safeWidth - 2) + "┤")

        // Rows
        val rows = listOf(
            "Active Provider" to shown(metrics.providerName) { it },
            "Total Tokens Used" to shown(metrics.totalTokensUsed) { "%,d".format(it) },
            "  - Prompt Tokens (est.)" to shown(metrics.promptTokens) { "%,d".format(it) },
            "  - Output Tokens" to shown(metrics.completionTokens) { "%,d".format(it) },
            "Cost Tier" to shown(metrics.costClass) { it },
            "Prompt Cost (USD, est.)" to shown(metrics.estimatedCostUsd) { "$%.4f".format(it) },
            "Requests left" to shown(metrics.requestsLeft) { "%,d, as the provider last said".format(it) },
            "Tokens left" to shown(metrics.tokensLeft) { "%,d, as the provider last said".format(it) }
        )

        rows.forEach { (label, value) ->
            val labelCol = theme.paint(Role.TEXT_MUTED, label.padEnd(26))
            val valCol = theme.paint(Role.ACCENT_FOCUS, value)
            val row = "$labelCol : $valCol"
            lines.add("│ " + TerminalText.ellipsize(row, innerWidth).padEnd(innerWidth) + " │")
        }

        // Box Bottom
        lines.add("╰" + "─".repeat(safeWidth - 2) + "╯")
        return lines
    }

    private fun <T : Any> shown(value: T?, text: (T) -> String): String = value?.let(text) ?: SessionFacts.UNMEASURED

    private fun renderBoxHeader(title: String, width: Int): String {
        val cleanTitle = " $title "
        val remaining = (width - cleanTitle.length - 2).coerceAtLeast(2)
        val left = remaining / 2
        val right = remaining - left
        return "╭" + "─".repeat(left) + cleanTitle + "─".repeat(right) + "╮"
    }
}

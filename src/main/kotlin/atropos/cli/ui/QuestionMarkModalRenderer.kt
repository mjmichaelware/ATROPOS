/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.cli.ui

import atropos.cli.input.KeybindingManager
import atropos.cli.taxonomy.HierarchicalCommandTaxonomy
import atropos.cli.ui.design.Role

/**
 * ATOM-UI-016: 3-Column Progressive Disclosure Modal (? and /?).
 *
 * Implements standardized beautiful box framing for interactive cheatsheets:
 * Column 1: Shortcuts, first those that work ([KeyboardLegend]), then the canonical ones not built yet.
 * Column 2: Commands (alphabetical trie with progressive drill-down descriptions).
 * Column 3: General Information about this session ([SessionFacts]).
 */
class QuestionMarkModalRenderer(
    private val theme: TerminalTheme
) {
    enum class ActiveView(val title: String) {
        SHORTCUTS("Shortcuts"),
        COMMANDS("Commands"),
        GENERAL_INFO("General Info")
    }

    private val taxonomy = HierarchicalCommandTaxonomy()
    private val mostUsedHeaderRenderer = MostUsedHeaderRenderer(theme)

    fun render(
        activeView: ActiveView,
        selectedIndex: Int,
        width: Int,
        isLeafExpanded: Boolean = false,
        facts: SessionFacts = SessionFacts(),
        /** How many shortcuts fit at once. The rest is reached by moving down. */
        room: Int = Int.MAX_VALUE
    ): List<String> {
        val safeWidth = width.coerceAtLeast(MINIMUM_CELLS)
        val innerWidth = safeWidth - 4
        val lines = mutableListOf<String>()

        val title = " ATROPOS CLI — Progressive Disclosure Modal (?) "
        lines.add(renderBoxHeader(title, safeWidth))

        val navKey = "Keyboard: ↑/↓ Navigate  ←/→ Switch View/Expand  enter Select  esc Close"
        lines.add(row(theme.paint(Role.TEXT_MUTED, navKey), innerWidth))
        lines.add("├" + "─".repeat(safeWidth - 2) + "┤")

        // Column tab bar
        val tabs = ActiveView.values().joinToString("  ") { view ->
            if (view == activeView) {
                theme.paint(Role.ACCENT_FOCUS, "[ ${view.title} ]")
            } else {
                theme.subdued("  ${view.title}  ")
            }
        }
        lines.add(row(tabs, innerWidth))
        lines.add("├" + "─".repeat(safeWidth - 2) + "┤")

        when (activeView) {
            ActiveView.SHORTCUTS -> renderShortcuts(lines, selectedIndex, innerWidth, room)
            ActiveView.COMMANDS -> renderCommands(lines, selectedIndex, innerWidth, isLeafExpanded)
            ActiveView.GENERAL_INFO -> renderGeneralInfo(lines, innerWidth, facts)
        }

        lines.add("╰" + "─".repeat(safeWidth - 2) + "╯")
        return lines
    }

    fun renderCategoryDefinitions(categoryQuery: String = "", selectedIndex: Int = 0, width: Int = 80): List<String> {
        val safeWidth = width.coerceAtLeast(MINIMUM_CELLS)
        val innerWidth = safeWidth - 4
        val lines = mutableListOf<String>()

        val title = " ATROPOS — Category Definition Mode (/?) "
        lines.add(renderBoxHeader(title, safeWidth))

        val nav = "Keyboard: ↑/↓ Navigate  enter Step into  esc Return"
        lines.add(row(theme.paint(Role.TEXT_MUTED, nav), innerWidth))
        lines.add("├" + "─".repeat(safeWidth - 2) + "┤")

        val nodes = taxonomy.stepInto(listOf(categoryQuery).filter { it.isNotBlank() })
        if (nodes.isEmpty() || categoryQuery.isBlank()) {
            val rootEntries = taxonomy.root.entries.sortedBy { it.key }
            rootEntries.forEachIndexed { index, (name, node) ->
                val isSelected = index == selectedIndex
                val cursor = if (isSelected) "❯ " else "  "
                val catStyled = if (isSelected) theme.paint(Role.ACCENT_FOCUS, name.uppercase().padEnd(16)) else theme.paint(Role.TEXT_PRIMARY, name.uppercase().padEnd(16))
                val actionsCount = "[${node.children.size} actions]"
                val desc = "${node.description} $actionsCount"
                val descStyled = if (isSelected) theme.strong(desc) else theme.subdued(desc)
                lines.add(row("$cursor$catStyled $descStyled", innerWidth))
            }
        } else {
            nodes.forEachIndexed { index, node ->
                val isSelected = index == selectedIndex
                val cursor = if (isSelected) "❯ " else "  "
                val tokStyled = if (isSelected) theme.paint(Role.ACCENT_FOCUS, node.token.padEnd(16)) else theme.paint(Role.TEXT_PRIMARY, node.token.padEnd(16))
                val desc = node.leafResolution ?: node.description
                val descStyled = if (isSelected) theme.strong(desc) else theme.subdued(desc)
                lines.add(row("$cursor$tokStyled $descStyled", innerWidth))
            }
        }

        lines.add("╰" + "─".repeat(safeWidth - 2) + "╯")
        return lines
    }

    /** How many rows the category window has to choose from. */
    val categories: Int get() = taxonomy.root.size

    /** How many rows [view] has to choose from. */
    fun choices(view: ActiveView): Int = when (view) {
        ActiveView.SHORTCUTS -> shortcuts.size
        ActiveView.COMMANDS -> commands.size
        ActiveView.GENERAL_INFO -> 0
    }

    /** The command in row [index], in the order the rows are drawn. */
    fun commandAt(index: Int): String? = mostUsedHeaderRenderer.drawnOrder(commands).getOrNull(index)

    private fun renderShortcuts(lines: MutableList<String>, selectedIndex: Int, innerWidth: Int, room: Int) {
        val first = (selectedIndex - room + 1).coerceIn(0, (shortcuts.size - room).coerceAtLeast(0))
        val shown = shortcuts.withIndex().drop(first).take(room)
        shown.forEach { (index, shortcut) ->
            val (keys, action) = shortcut
            val prefix = if (index == selectedIndex) "❯ " else "  "
            val keyStyled = theme.paint(Role.ACCENT_FOCUS, keys.padEnd(KEY_CELLS))
            val actStyled = if (index == selectedIndex) theme.paint(Role.TEXT_PRIMARY, action) else theme.subdued(action)
            lines.add(row("$prefix$keyStyled $actStyled", innerWidth))
        }
        if (shown.size < shortcuts.size) {
            lines.add(row(theme.subdued("  ${first + 1}-${first + shown.size} of ${shortcuts.size}, ↑/↓ for the rest"), innerWidth))
        }
    }

    private fun renderCommands(lines: MutableList<String>, selectedIndex: Int, innerWidth: Int, isLeafExpanded: Boolean = false) {
        val rendered = mostUsedHeaderRenderer.render(commands, selectedIndex, innerWidth)
        rendered.forEach { rLine ->
            lines.add(row(rLine, innerWidth))
        }

        val selectedCmd = commandAt(selectedIndex)
        if (isLeafExpanded && selectedCmd != null) {
            val leaf = atropos.cli.help.CommandLeafRegistry.getOrDefault(selectedCmd, commands.toMap().getValue(selectedCmd))
            val leafLines = atropos.cli.help.CommandLeafRegistry.render(leaf, isExpanded = true, theme = theme, width = innerWidth)
            leafLines.forEach { lLine ->
                lines.add(row(lLine, innerWidth))
            }
        }
    }

    private fun renderGeneralInfo(lines: MutableList<String>, innerWidth: Int, facts: SessionFacts) {
        val infoItems = listOf(
            "Project" to facts.project,
            "Branch" to facts.branch,
            "Engine Version" to facts.version,
            "Active Provider" to facts.provider,
            "Agent Mode" to facts.agentMode,
            "Hardware Arch" to System.getProperty("os.arch"),
            "Operating System" to System.getProperty("os.name")
        )

        infoItems.forEach { (label, value) ->
            val labelStyled = theme.paint(Role.TEXT_MUTED, label.padEnd(KEY_CELLS))
            val valueStyled = theme.paint(Role.TEXT_PRIMARY, value ?: SessionFacts.UNMEASURED)
            lines.add(row("$labelStyled : $valueStyled", innerWidth))
        }
    }

    private fun row(text: String, innerWidth: Int): String =
        "│ " + TerminalText.padEnd(TerminalText.ellipsize(text, innerWidth), innerWidth) + " │"

    private fun renderBoxHeader(title: String, width: Int): String {
        val cleanTitle = TerminalText.ellipsize(" $title ", width - 4)
        val rem = (width - cleanTitle.length - 2).coerceAtLeast(2)
        val left = rem / 2
        val right = rem - left
        return "╭" + "─".repeat(left) + cleanTitle + "─".repeat(right) + "╮"
    }

    private companion object {
        const val MINIMUM_CELLS = 24
        const val KEY_CELLS = 16

        val shortcuts: List<Pair<String, String>> = run {
            val working = KeyboardLegend.all().flatMap { (_, bindings) -> bindings }
            val keys = working.flatMap { it.keys.split(" ") }.toSet()
            working.map { it.keys to it.action } +
                KeybindingManager.CANONICAL_SHORTCUTS.filter { it.key !in keys }.map { it.key to "Not built yet: ${it.description}" }
        }

        val commands = listOf(
            "/agent" to "Autonomous agent lifecycle and parallel dispatch",
            "/repo" to "CAS-backed repository inspection and atomic mutation",
            "/memory" to "Lakehouse episodic memory and learned heuristic recall",
            "/governance" to "Cryptographic policy gates, audit, and custodian",
            "/toolchain" to "Cross-platform compiler doctor, testing, and MCP",
            "/session" to "Session history and a browser mirror of this terminal",
            "/system" to "Theme selection, verbosity levels, aliases, and config",
            "/verify" to "Deterministic verification gate and test suite runner",
            "/help" to "Hierarchical command taxonomy and interactive guides",
            "/plan" to "Read-only plan mode without filesystem mutations",
            "/architect" to "Not built yet: have a second model check a plan",
            "/goal" to "Start a long-horizon goal",
            "/compact" to "Not built yet: shorten a conversation",
            "/batch" to "Not built yet: schedule parallel work",
            "/simplify" to "Not built yet: simplify code",
            "/map" to "List the packages and names the Kotlin source declares",
            "/lint" to "Check tracked files against the architecture rules"
        )
    }
}

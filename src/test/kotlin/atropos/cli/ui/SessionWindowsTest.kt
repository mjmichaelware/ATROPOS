/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.cli.ui

import atropos.cli.config.ConfigurationManager
import atropos.cli.input.KeyEvent
import atropos.cli.session.QuotaSessionTracker
import atropos.cli.ui.CliModalStateMachine.ModalOutcome
import atropos.cli.ui.QuestionMarkModalRenderer.ActiveView
import atropos.core.AtroposRepoRootLocator
import atropos.core.provider.GitRepositoryMetadataReader
import atropos.core.verification.charter.Charter
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

@Charter(
    id = "CH-session-windows-01",
    guards = ["SD12-AF-02"],
    statement = "If a window tells the owner something about the session, then it was read from the session, and what nobody measured says so.",
    hit = "Branch, provider, tokens and limits come from this session, every shortcut can be reached, and enter runs the line that is marked.",
    miss = "A window shows an invented version or limit, offers a key that nothing listens for, or runs another command than the marked one.",
    reviewBy = "2027-06-23"
)
class SessionWindowsTest {
    private val theme = TerminalTheme(ConfigurationManager(envProvider = { null }, hasConsole = false))
    private val help = QuestionMarkModalRenderer(theme)

    private fun plain(lines: List<String>) = lines.map(TerminalText::stripAnsi)
    private fun row(lines: List<String>, label: String) = plain(lines).single { label in it }

    @Test
    fun `the facts are those of this session`() {
        val tracker = QuotaSessionTracker().apply { recordPrompt("x".repeat(400), 0.01) }
        val facts = SessionFacts.read("groq", tracker)
        val branch = GitRepositoryMetadataReader().readBranch(AtroposRepoRootLocator.resolve()).value
        assertContains(row(help.render(ActiveView.GENERAL_INFO, 0, 80, facts = facts), "Branch"), ": $branch")

        val cost = CostPeekModalRenderer(theme).render(facts, 80)
        assertContains(row(cost, "Active Provider"), "groq")
        assertContains(row(cost, "Prompt Tokens"), ": 100 ")
        assertContains(row(cost, "Prompt Cost"), "$1.0000")
        assertContains(row(cost, "Output Tokens"), SessionFacts.UNMEASURED)
    }

    @Test
    fun `what nobody measured says so`() {
        val nothing = SessionFacts()
        listOf("Project", "Branch", "Engine Version", "Active Provider", "Agent Mode").forEach {
            assertContains(row(help.render(ActiveView.GENERAL_INFO, 0, 80, facts = nothing), it), SessionFacts.UNMEASURED)
        }
        listOf("Active Provider", "Total Tokens", "Cost Tier", "Requests left", "Tokens left").forEach {
            assertContains(row(CostPeekModalRenderer(theme).render(nothing, 80), it), SessionFacts.UNMEASURED)
        }
    }

    @Test
    fun `every shortcut can be reached, and none works that is not built`() {
        val all = plain(help.render(ActiveView.SHORTCUTS, 0, 100))
        assertContains(all.single { "ctrl+t " in it }, "open a new tab")
        assertContains(all.single { "ctrl+g " in it }, "Not built yet")

        val window = CliModalStateMachine(theme)
        assertTrue(window.checkAutoTrigger("?"))
        val seen = mutableSetOf<String>()
        repeat(help.choices(ActiveView.SHORTCUTS) + 5) {
            val marked = plain(window.render(100)).single { "❯ " in it }
            seen += marked.replace("❯", " ")
            window.handleKey(KeyEvent.ArrowDown, 100)
        }
        assertEquals(help.choices(ActiveView.SHORTCUTS), seen.size)
        assertTrue(all.map { it.replace("❯", " ") }.containsAll(seen))
    }

    @Test
    fun `enter runs the command that is marked`() {
        repeat(help.choices(ActiveView.COMMANDS)) { row ->
            val window = CliModalStateMachine(theme)
            window.checkAutoTrigger("?")
            window.handleKey(KeyEvent.Tab, 100)
            repeat(row) { window.handleKey(KeyEvent.ArrowDown, 100) }
            val before = plain(window.render(100))
            val outcome = window.handleKey(KeyEvent.Enter, 100)
            val command = assertIs<ModalOutcome.Execute>(outcome).command
            assertContains(before.single { "❯ " in it }, "❯ $command ")
        }
    }

    @Test
    fun `the windows fit a phone`() {
        val facts = SessionFacts.read("groq", QuotaSessionTracker())
        val drawn = ActiveView.entries.flatMap { help.render(it, 0, 46, facts = facts) } + help.renderCategoryDefinitions(width = 46)
        assertEquals(setOf(46), drawn.map(TerminalText::cellWidth).toSet())
        assertFalse(plain(drawn).any { "0x8f2a" in it })
    }
}

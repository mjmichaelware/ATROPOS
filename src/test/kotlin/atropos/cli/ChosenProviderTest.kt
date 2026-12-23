/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.cli

import atropos.cli.config.ConfigurationManager
import atropos.cli.session.QuotaSessionTracker
import atropos.cli.ui.AnsiTerminalEngine
import atropos.cli.ui.PlainTerminalOutput
import atropos.core.AIProvider
import atropos.core.ApiKeys
import atropos.core.AtroposConfig
import atropos.core.LakehouseConfig
import atropos.core.ProviderFactory
import atropos.core.RuntimeConfig
import atropos.core.provider.ApiCapability
import atropos.core.provider.ProviderCascadeRouter
import atropos.core.provider.StaticProviderDescriptorRegistry
import atropos.core.verification.charter.Charter
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-chosen-provider-01",
    guards = ["SD12-AF-02"],
    statement = "If the owner chooses a provider, then that provider is asked first, and another one only after it has failed.",
    hit = "The first question goes to the chosen provider, and when it fails the free ones follow.",
    miss = "The screen names the chosen provider while another one is asked, or a locked paid provider is asked because it was chosen.",
    reviewBy = "2027-06-23"
)
class ChosenProviderTest {
    private val asked = mutableListOf<String>()
    private val registry = StaticProviderDescriptorRegistry()

    private fun cascade(failing: Set<String> = emptySet()) = ProviderCascadeRouter(
        factory = ProviderFactory(),
        localHealth = { false },
        localOnly = { false },
        providerResolver = { id ->
            object : AIProvider {
                override val name: String = id
                override fun complete(prompt: String, context: String): String {
                    asked += id
                    return if (id in failing) error("maximum context length exceeded") else "answer"
                }
            }
        }
    )

    /** Every provider that was asked, in order. */
    private fun chat(chosen: String, cascade: ProviderCascadeRouter = cascade()): List<String> {
        asked.clear()
        val output = PrintStream(ByteArrayOutputStream())
        val config = AtroposConfig(ApiKeys("", "", "", ""), LakehouseConfig("lakehouse", "lakehouse/vector.db"), RuntimeConfig(chosen, 0.2))
        val engine = AnsiTerminalEngine(ConfigurationManager(), plainOutput = PlainTerminalOutput(out = output, errors = output))
        ProviderChatDispatcher(config, engine, QuotaSessionTracker(), { 0.0 }, cascadeRouter = cascade).dispatch("Say hello.", chosen)
        return asked.toList()
    }

    /** The free providers that are not programs on this device. */
    private val free = cascade().providerOrderPreview("groq").filter { id ->
        registry.getById(id)?.let { !it.isPaid() && !it.hasCapability(ApiCapability.LOCAL_TOOL) } == true
    }

    @Test
    fun `the chosen provider is asked first`() {
        assertTrue(free.size > 2, "$free")
        free.forEach { chosen -> assertEquals(listOf(chosen), chat(chosen)) }
    }

    @Test
    fun `when it fails another one answers`() {
        val chosen = free.last()
        val providers = chat(chosen, cascade(failing = setOf(chosen)))
        assertEquals(chosen, providers.first())
        assertEquals(2, providers.size, "$providers")
        assertTrue(providers.last() in free, "$providers")
    }

    @Test
    fun `a paid provider that is locked is not asked for being chosen`() {
        val paid = registry.getPaidLocked().map { it.id }.first { it in cascade().providerOrderPreview("groq") }
        val providers = chat(paid)
        assertTrue(providers.isNotEmpty())
        assertFalse(paid in providers, "$providers")
    }
}

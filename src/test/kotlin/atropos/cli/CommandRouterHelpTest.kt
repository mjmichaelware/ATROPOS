package atropos.cli

import atropos.cli.config.ConfigurationManager
import atropos.cli.session.QuotaSessionTracker
import atropos.cli.ui.AnsiTerminalEngine
import atropos.cli.ui.PlainTerminalOutput
import atropos.core.AIProvider
import atropos.core.ApiKeys
import atropos.core.AtroposConfig
import atropos.core.LakehouseConfig
import atropos.core.RuntimeConfig
import atropos.core.verification.charter.Charter
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@Charter(
    id = "CH-router-help-01",
    guards = ["SD12-AF-02"],
    statement = "If a line is a command, then it is carried out by its own handler, and no model is asked about it.",
    hit = "Help, status and a factory request do what they are named for, and the injected model is never called.",
    miss = "A command is sent to a model as conversation, or plain conversation starts a build.",
    reviewBy = "2027-06-23"
)
class CommandRouterHelpTest {
    @Test
    fun help_variants_render_help_without_provider_chat() {
        mapOf(
            "?" to listOf("Shortcuts", "ctrl+c"),
            "/?" to listOf("Category Definition Mode"),
            "/help" to listOf("COMMANDS", "/help"),
            "/usage" to listOf("COMMANDS", "/help"),
            "help" to listOf("COMMANDS", "/help")
        ).forEach { (input, expected) ->
            val root = Files.createTempDirectory("atropos-router-help-")
            val out = ByteArrayOutputStream()
            var providerCalls = 0
            val router = newRouter(root, out) {
                providerCalls += 1
                "provider chat should not receive help"
            }

            val result = router.handleInput(input)

            assertEquals(RouterOutcome.CONTINUE, result, input)
            assertEquals(0, providerCalls, input)
            val rendered = out.toString()
            expected.forEach { assertTrue(rendered.contains(it), "$input does not show $it: $rendered") }
        }
    }

    @Test
    fun explicit_self_host_status_remains_read_only_and_skips_provider_chat() {
        val root = Files.createTempDirectory("atropos-router-self-host-")
        val out = ByteArrayOutputStream()
        var providerCalls = 0
        val router = newRouter(root, out) {
            providerCalls += 1
            "provider chat should not receive self-host status"
        }

        val result = router.handleInput("/self-host status")

        assertEquals(RouterOutcome.CONTINUE, result)
        assertEquals(0, providerCalls)
        assertTrue(out.toString().contains("SELF-HOST STATUS"), out.toString())
    }

    @Test
    fun slash_factory_request_uses_factory_command_and_not_provider_chat() {
        val root = Files.createTempDirectory("atropos-router-factory-")
        val out = ByteArrayOutputStream()
        var providerCalls = 0
        var factoryPrompt = ""
        val engine = AnsiTerminalEngine(
            capabilities = ConfigurationManager(),
            plainOutput = PlainTerminalOutput(
                out = PrintStream(out),
                errors = PrintStream(ByteArrayOutputStream())
            )
        )
        val factory = FactoryCommandHandler(engine, runFactory = { prompt ->
            factoryPrompt = prompt
            "generated_project=.atropos/generated-projects/notes"
        })
        val router = CommandRouter(
            config = AtroposConfig(
                ApiKeys("", "", "", ""),
                LakehouseConfig(root.resolve("lakehouse").toString(), root.resolve("lakehouse/vector.db").toString()),
                RuntimeConfig("fake", 0.2)
            ),
            uiEngine = engine,
            sessionTracker = QuotaSessionTracker(),
            factoryCommandOverride = factory,
            providerResolver = {
                object : AIProvider {
                    override val name: String = "fake"
                    override fun complete(prompt: String, context: String): String {
                        providerCalls += 1
                        return "unexpected provider path"
                    }
                }
            }
        )

        router.handleInput("/factory run build a simple notes CLI with tests and README")

        assertEquals("build a simple notes CLI with tests and README", factoryPrompt)
        assertEquals(0, providerCalls)
        assertTrue(out.toString().contains("generated_project"), out.toString())

        router.handleInput("/app factory run build a simple notes CLI with tests and README")
        assertEquals("build a simple notes CLI with tests and README", factoryPrompt)

        router.handleInput("/app run build a simple notes CLI with tests and README")
        assertEquals("build a simple notes CLI with tests and README", factoryPrompt)
    }

    @Test
    fun plain_natural_language_stays_on_active_tab_and_never_runs_factory() {
        val root = Files.createTempDirectory("atropos-router-conversation-")
        val out = ByteArrayOutputStream()
        var factoryRuns = 0
        val engine = AnsiTerminalEngine(
            capabilities = ConfigurationManager(),
            plainOutput = PlainTerminalOutput(
                out = PrintStream(out),
                errors = PrintStream(ByteArrayOutputStream())
            )
        )
        val factory = FactoryCommandHandler(engine, runFactory = {
            factoryRuns += 1
            "generated_project=unexpected"
        })
        val router = CommandRouter(
            config = AtroposConfig(
                ApiKeys("", "", "", ""),
                LakehouseConfig(root.resolve("lakehouse").toString(), root.resolve("lakehouse/vector.db").toString()),
                RuntimeConfig("fake", 0.2)
            ),
            uiEngine = engine,
            sessionTracker = QuotaSessionTracker(),
            factoryCommandOverride = factory,
            providerResolver = {
                object : AIProvider {
                    override val name: String = "fake"
                    override fun complete(prompt: String, context: String): String = "Hello! How can I help?"
                }
            }
        )
        val activeBefore = router.tabs.active

        listOf("hi", "build a simple notes CLI with tests and README").forEach { input ->
            router.handleInput(input)

            assertEquals(activeBefore, router.tabs.active, input)
            assertEquals(1, router.tabs.snapshot().tabs.size, input)
        }
        assertEquals(0, factoryRuns, "natural language must not reach the factory")
        assertTrue(!out.toString().contains("no unified diff found", ignoreCase = true), out.toString())
    }

    @Test
    fun a_sentence_is_conversation_even_if_it_begins_with_the_word_of_a_command() {
        listOf("design a page for my shop", "continue the story about the fox", "check whether this is true").forEach { input ->
            val asked = mutableListOf<String>()
            newRouter(Files.createTempDirectory("atropos-router-sentence-"), ByteArrayOutputStream()) { "answer".also { _ -> asked += it } }
                .handleInput(input)
            assertEquals(1, asked.size, input)
            assertTrue(asked.single().contains(input), asked.single())
        }
    }

    @Test
    fun self_host_help_renders_help_without_provider_chat() {
        val root = Files.createTempDirectory("atropos-router-self-host-help-")
        val out = ByteArrayOutputStream()
        var providerCalls = 0
        val router = newRouter(root, out) {
            providerCalls += 1
            "provider chat should not receive self-host help"
        }

        val result = router.handleInput("/self-host help")

        assertEquals(RouterOutcome.CONTINUE, result)
        assertEquals(0, providerCalls)
        val rendered = out.toString()
        assertTrue(rendered.contains("COMMANDS"), rendered)
        assertTrue(rendered.contains("/self-host"), rendered)
    }

    private fun newRouter(
        root: java.nio.file.Path,
        out: ByteArrayOutputStream,
        providerComplete: (String) -> String
    ): CommandRouter = CommandRouter(
        config = AtroposConfig(
            ApiKeys("", "", "", ""),
            LakehouseConfig(root.resolve("lakehouse").toString(), root.resolve("lakehouse/vector_storage.db").toString()),
            RuntimeConfig("fake", 0.2)
        ),
        uiEngine = AnsiTerminalEngine(
            capabilities = ConfigurationManager(),
            plainOutput = PlainTerminalOutput(
                out = PrintStream(out),
                errors = PrintStream(ByteArrayOutputStream())
            )
        ),
        sessionTracker = QuotaSessionTracker(),
        providerResolver = {
            object : AIProvider {
                override val name: String = "fake"
                override fun complete(prompt: String, context: String): String = providerComplete(prompt)
            }
        }
    )
}

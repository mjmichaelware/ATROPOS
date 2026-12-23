/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.cli

import atropos.cli.config.ConfigurationManager
import atropos.cli.session.QuotaSessionTracker
import atropos.cli.shell.ShellCommandRunner
import atropos.cli.ui.AnsiTerminalEngine
import atropos.cli.ui.PlainTerminalOutput
import atropos.core.AIProvider
import atropos.core.ApiKeys
import atropos.core.AtroposConfig
import atropos.core.LakehouseConfig
import atropos.core.RuntimeConfig
import atropos.core.factory.AppIntent
import atropos.core.factory.AppProjectSpec
import atropos.core.factory.FactoryClarificationRequest
import atropos.core.factory.FactoryLineageFactory
import atropos.core.nl.NlEntryPipeline
import atropos.core.verification.charter.Charter
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@Charter(
    id = "CH-mentioned-document-01",
    guards = ["SD12-AF-02"],
    statement = "If a command is given a document, by its name or written out, then it gets the whole text of that document, exactly as it is.",
    hit = "Line breaks, quotes, pipes, other mentions and the last line of a long document arrive unchanged, and a missing document stops a build.",
    miss = "A document is cut, taken for commands, mixed with other files, or replaced by its own file name.",
    reviewBy = "2027-06-23"
)
class MentionedDocumentTest {
    private val root: Path = Files.createTempDirectory("mentioned-")
    private val errors = ByteArrayOutputStream()
    private val built = mutableListOf<String>()
    private val questions = mutableListOf<String>()

    private val spec = "# Notes\n\nIt's \"quick\n- 'one | two\n- see @other.md \\ and me@example.com\n\n" +
        "The tool keeps notes.\n".repeat(12_000) + "The last line counts too."

    private val engine = AnsiTerminalEngine(
        capabilities = ConfigurationManager(),
        plainOutput = PlainTerminalOutput(out = PrintStream(ByteArrayOutputStream()), errors = PrintStream(errors))
    )
    private val router: CommandRouter by lazy {
        CommandRouter(
            config = AtroposConfig(
                ApiKeys("", "", "", ""),
                LakehouseConfig(root.resolve("lakehouse").toString(), root.resolve("lakehouse/vector.db").toString()),
                RuntimeConfig("fake", 0.2)
            ),
            uiEngine = engine,
            sessionTracker = QuotaSessionTracker(),
            shellRunner = ShellCommandRunner(initialDirectory = root),
            factoryCommandOverride = FactoryCommandHandler(engine, runFactory = { prompt -> "built".also { built += prompt } }),
            providerResolver = {
                object : AIProvider {
                    override val name: String = "fake"
                    override fun complete(prompt: String, context: String): String = "answer".also { questions += prompt }
                }
            }
        )
    }

    private fun write(name: String, text: String) = Files.writeString(root.resolve(name), text)

    @Test
    fun `a document written out in the command itself is built from as it is`() {
        val document = "Say \"lines: N\".\n/exit\n  - it's 'one\n"
        router.handleCommand("/" + CommandLexer.line(listOf("factory", "run", document)))
        router.handleInput("/factory run Say \"lines: N\".\n\n  - it's 'one")
        assertEquals(listOf(document, "Say \"lines: N\".\n\n  - it's 'one"), built)
        assertEquals("", errors.toString())
    }

    @Test
    fun `a build gets the document exactly as it is in the file`() {
        write("spec.md", spec)
        write("other.md", "SOMETHING ELSE")
        router.handleInput("/factory run implement @spec.md.")
        assertEquals(1, built.size, errors.toString())
        assertTrue(built.single() == "implement $spec.", "the document arrived changed, ${built.single().length} characters long")
    }

    @Test
    fun `a build does not start without its document`() {
        write("empty.md", " \n")
        listOf("missing.md", "empty.md").forEach { name ->
            errors.reset()
            router.handleInput("/factory run implement @$name")
            assertContains(errors.toString(), name)
        }
        assertEquals(emptyList(), built)
    }

    @Test
    fun `what a program is given stays as it was typed`() {
        write("other.md", "SOMETHING ELSE")
        val pipeline = NlEntryPipeline(listOf(root))
        fun given(vararg words: String) = MentionedDocuments.read(words.joinToString(" "), words.toList(), pipeline).applyTo(words.last())
        assertEquals("@other.md", given("/shell", "echo", "@other.md"))
        assertEquals("SOMETHING ELSE", given("/factory", "run", "@other.md"))
    }

    @Test
    fun `a saved document is the same when the run is resumed`() {
        FactoryLineageFactory.prepare(root, "run-1", spec, AppProjectSpec(spec, AppIntent("notes", "cli", emptyList())), localOnly = true)
        val saved = FactoryClarificationRequest.loadPrompt(root.resolve(".atropos/research/factory/run-1"))
        assertTrue(saved == spec, "the saved request changed, ${saved.length} characters long")
    }

    @Test
    fun `yes to a risky request runs it once`() {
        router.handleInput("how much would I have to spend money on this")
        assertEquals(emptyList(), questions)
        router.handleInput("yes")
        assertEquals(1, questions.size)
    }
}

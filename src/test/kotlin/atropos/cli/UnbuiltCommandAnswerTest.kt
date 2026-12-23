/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.cli

import atropos.cli.commands.UnbuiltCommands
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
    id = "CH-unbuilt-commands-01",
    guards = ["SD12-AF-02"],
    statement = "If nothing is built behind a command, then running it is an error that says nothing was changed.",
    hit = "Each command on the list of unbuilt ones raises an error when it is typed.",
    miss = "A command with nothing behind it reports success.",
    reviewBy = "2027-06-23"
)
class UnbuiltCommandAnswerTest {
    private val root = Files.createTempDirectory("atropos-unbuilt-")
    private val errors = ByteArrayOutputStream()
    private val engine = AnsiTerminalEngine(
        capabilities = ConfigurationManager(),
        plainOutput = PlainTerminalOutput(out = PrintStream(ByteArrayOutputStream()), errors = PrintStream(errors))
    )
    private val router = CommandRouter(
        config = AtroposConfig(
            ApiKeys("", "", "", ""),
            LakehouseConfig(root.resolve("lakehouse").toString(), root.resolve("lakehouse/vector.db").toString()),
            RuntimeConfig("fake", 0.2)
        ),
        uiEngine = engine,
        sessionTracker = QuotaSessionTracker(),
        providerResolver = {
            object : AIProvider {
                override val name: String = "fake"
                override fun complete(prompt: String, context: String): String = error("no command here may ask a model")
            }
        }
    )

    @Test
    fun an_unbuilt_command_is_an_error_not_a_success() {
        for (command in UnbuiltCommands.names) {
            val before = engine.errorCount
            errors.reset()

            router.handleInput(command)

            assertEquals(before + 1, engine.errorCount, command)
            assertTrue(errors.toString().contains("built yet"), "$command: $errors")
        }
    }

    @Test
    fun a_word_that_is_not_in_the_menu_is_still_looked_up_as_a_synonym() {
        for (command in listOf("/squash", "/dual-model", "/fan-out")) {
            val before = engine.errorCount

            router.handleInput(command)

            assertEquals(before + 1, engine.errorCount, command)
        }
    }
}

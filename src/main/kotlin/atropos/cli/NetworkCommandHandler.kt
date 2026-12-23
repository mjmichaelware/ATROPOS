/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.cli

import atropos.cli.input.DeviceOwnerTerminal
import atropos.cli.ui.AnsiTerminalEngine
import atropos.core.security.NetworkPermission
import atropos.core.security.OwnerTerminal

/**
 * `/network` in a session and `atropos network` in a terminal.
 *
 * A session also takes commands from the browser, other programs and agents, so it can show the
 * switch and turn it off, but only the owner's own terminal turns it on.
 */
class NetworkCommandHandler(
    private val uiEngine: AnsiTerminalEngine,
    private val permission: NetworkPermission = NetworkPermission()
) {
    fun execute(tokens: List<String>): RouterOutcome {
        when (tokens.getOrNull(1)?.lowercase()) {
            null, "status" -> uiEngine.renderBlock(state(permission))
            "off" -> uiEngine.renderNotice(permission.switchOff().message)
            "on" -> uiEngine.renderError(
                "only you can switch this on, in a terminal of your own: atropos network on. Then type /network here."
            )
            else -> uiEngine.renderError("usage: /network [status|off]")
        }
        return RouterOutcome.CONTINUE
    }

    companion object {
        /** Runs `atropos network …` and gives the exit code. */
        fun inTerminal(
            arguments: List<String>,
            permission: NetworkPermission = NetworkPermission(),
            terminal: () -> OwnerTerminal? = { DeviceOwnerTerminal.open() },
            say: (String) -> Unit = ::println
        ): Int = when (arguments.firstOrNull()?.lowercase()) {
            null, "status" -> 0.also { state(permission).forEach(say) }
            "on" -> permission.switchOn(terminal()).let { say(it.message); if (it.on) 0 else 1 }
            "off" -> permission.switchOff().let { say(it.message); if (it.on) 1 else 0 }
            else -> 2.also { say("usage: atropos network [status|on|off]") }
        }

        private fun state(permission: NetworkPermission): List<String> = listOf(
            "connected services: " + if (permission.enforce()) "on" else "off",
            "  they are: ${NetworkPermission.OPENS}",
            "  models are not affected; they have their own keys",
            "  switch: atropos network on, atropos network off"
        )
    }
}

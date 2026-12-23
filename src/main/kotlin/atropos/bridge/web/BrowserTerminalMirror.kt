/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.bridge.web

import atropos.cli.ui.TerminalOutputTap
import java.io.IOException

/** The one browser mirror of this terminal, opened by `--web` or `/session teleport`. */
object BrowserTerminalMirror {
    private var server: TerminalMirrorSocketServer? = null

    /** Opens the mirror when it isn't open yet and says what is true afterwards. */
    @Synchronized
    fun open(port: Int = 8787): String {
        val running = server
        if (running != null) return describe(running)
        val started = TerminalMirrorSocketServer(port)
        try {
            started.start()
        } catch (failure: IOException) {
            return "The terminal mirror could not open port $port: ${failure.message}"
        }
        val feed = TerminalMirrorFeed(send = started::broadcastFrame, onLost = started::disconnectAll)
        TerminalOutputTap.watch(feed::offer)
        server = started
        return describe(started)
    }

    private fun describe(mirror: TerminalMirrorSocketServer): String =
        "Terminal mirror open at ws://127.0.0.1:${mirror.address?.port}. Browsers on this device can watch; typing there does nothing yet."
}

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.bridge.web

import java.util.concurrent.ArrayBlockingQueue

/**
 * Passes terminal output on in order without ever making the terminal wait for a slow browser.
 * When the browser falls too far behind, [onLost] runs: a mirror with a gap would show a false screen.
 */
class TerminalMirrorFeed(
    private val send: (ByteArray) -> Unit,
    private val onLost: () -> Unit,
    capacity: Int = 4096
) : AutoCloseable {
    private val waiting = ArrayBlockingQueue<ByteArray>(capacity)
    private val worker = Thread({
        try {
            while (true) send(waiting.take())
        } catch (_: InterruptedException) {
            // closed
        }
    }, "atropos-terminal-mirror-feed").apply {
        isDaemon = true
        start()
    }

    fun offer(shown: ByteArray) {
        if (waiting.offer(shown)) return
        waiting.clear()
        onLost()
    }

    override fun close() = worker.interrupt()
}

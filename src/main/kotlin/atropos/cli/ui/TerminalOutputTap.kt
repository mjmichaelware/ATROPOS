/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.cli.ui

import java.io.OutputStream
import java.util.concurrent.CopyOnWriteArrayList

/** Hands every byte the terminal shows to whoever is watching, after the terminal itself has it. */
object TerminalOutputTap {
    private val watchers = CopyOnWriteArrayList<(ByteArray) -> Unit>()

    fun watch(watcher: (ByteArray) -> Unit): AutoCloseable {
        watchers += watcher
        return AutoCloseable { watchers -= watcher }
    }

    fun over(terminal: OutputStream): OutputStream = object : OutputStream() {
        override fun write(value: Int) = write(byteArrayOf(value.toByte()), 0, 1)

        override fun write(bytes: ByteArray, offset: Int, length: Int) {
            terminal.write(bytes, offset, length)
            if (watchers.isEmpty() || length == 0) return
            val shown = bytes.copyOfRange(offset, offset + length)
            watchers.forEach { it(shown) }
        }

        override fun flush() = terminal.flush()

        override fun close() = terminal.close()
    }
}

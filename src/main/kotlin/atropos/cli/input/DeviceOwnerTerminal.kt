/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.cli.input

import atropos.core.security.OwnerTerminal
import java.io.Console
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/** Finds the terminal the owner types at. What is piped in is not typed, so it is never read. */
object DeviceOwnerTerminal {
    fun open(device: File = File("/dev/tty")): OwnerTerminal? =
        System.console()?.takeIf(::isTyped)?.let(::AtConsole) ?: onDevice(device)

    /** From Java 22 on there is a console even when the input is a pipe, and only it can tell. */
    private fun isTyped(console: Console): Boolean =
        runCatching { Console::class.java.getMethod("isTerminal").invoke(console) as Boolean }.getOrDefault(true)

    /** Some terminals on phones and in the cloud have no console, only the device. */
    private fun onDevice(device: File): OwnerTerminal? = runCatching {
        val hiding = TerminalModeManager(device)
        AtDevice(device.inputStream(), device.outputStream(), hide = hiding::enableRawMode, show = hiding::close)
    }.getOrNull()

    private class AtConsole(private val console: Console) : OwnerTerminal {
        override fun line(prompt: String): String? = console.readLine("%s", prompt)
        override fun hidden(prompt: String): CharArray? = console.readPassword("%s", prompt)
    }
}

/** Reads what is typed at [input], key by key. */
internal class AtDevice(
    private val input: InputStream,
    private val output: OutputStream,
    private val hide: () -> Boolean,
    private val show: () -> Unit
) : OwnerTerminal {
    override fun line(prompt: String): String? {
        say(prompt)
        return typed()
    }

    override fun hidden(prompt: String): CharArray? {
        if (!hide()) return null
        return try {
            say(prompt)
            typed()?.toCharArray()
        } finally {
            show()
            say("\n")
        }
    }

    private fun typed(): String? {
        val bytes = ArrayList<Byte>()
        while (true) {
            when (val key = input.read()) {
                END, BREAK -> return null
                // What is pasted arrives between two marks the terminal adds.
                '\n'.code, '\r'.code ->
                    return BracketedPasteIngestionPipeline.sanitizeInput(bytes.toByteArray().toString(Charsets.UTF_8))
                BACKSPACE, DELETE -> bytes.removeLastOrNull()
                else -> bytes.add(key.toByte())
            }
        }
    }

    private fun say(text: String) {
        output.write(text.toByteArray())
        output.flush()
    }

    private companion object {
        const val END = -1
        const val BREAK = 3
        const val BACKSPACE = 8
        const val DELETE = 127
    }
}

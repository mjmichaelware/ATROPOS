/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.integration

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import kotlin.concurrent.thread

/** A server running here: one message per line into it and out of it, at most [maxBytes] out in all. */
internal class McpStdioWire(process: Process, private val maxBytes: Int) : McpWire {
    private val writer = process.outputStream.bufferedWriter(StandardCharsets.UTF_8)
    private val output = process.inputStream.buffered()
    private var received = 0

    init {
        // Servers keep their log here. Left unread, a full pipe would stop them in mid-sentence.
        thread(isDaemon = true, name = "mcp-server-log") {
            runCatching { process.errorStream.use { it.transferTo(OutputStream.nullOutputStream()) } }
        }
    }

    override fun send(message: String, wantsAnswer: Boolean): Sequence<String> {
        writer.write(message + "\n")
        writer.flush()
        return if (wantsAnswer) generateSequence(::line) else emptySequence()
    }

    private fun line(): String? {
        val bytes = ByteArrayOutputStream()
        while (true) {
            val next = output.read()
            if (next == '\n'.code || next < 0 && bytes.size() > 0) return bytes.toString(StandardCharsets.UTF_8)
            if (next < 0) return null
            require(++received <= maxBytes) { "MCP response exceeds the bounded response size" }
            bytes.write(next)
        }
    }
}

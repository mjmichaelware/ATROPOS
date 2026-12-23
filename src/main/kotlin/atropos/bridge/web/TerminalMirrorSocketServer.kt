/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.bridge.web

import java.io.InputStream
import java.io.OutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ATOM-WEB-015: OpenCode-Style Binary WebSocket Terminal Mirror.
 *
 * Serves a full-duplex WebSocket stream mirroring CLI xterm.js sessions
 * into browser canvases with 0 REST polling on port 8787.
 * Mathematical Invariant: State(BrowserTerminal) = State(CliTerminal) at all sync points.
 */
class TerminalMirrorSocketServer(val port: Int = 8787) {

    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private val clientSockets = CopyOnWriteArrayList<Socket>()
    private val sending = Any()
    private val pipedOutput = PipedOutputStream()
    private val pipedInput = PipedInputStream(pipedOutput)

    fun start() {
        if (!running.compareAndSet(false, true)) return

        val server = try {
            // Whoever connects sees the terminal, so only this device may.
            ServerSocket(port, 50, InetAddress.getLoopbackAddress())
        } catch (failure: java.io.IOException) {
            running.set(false)
            throw failure
        }
        serverSocket = server

        val acceptorThread = Thread({
            while (running.get() && !server.isClosed) {
                try {
                    handleClient(server.accept())
                } catch (_: Exception) {
                    // Socket closed or connection interrupted
                }
            }
        }, "atropos-terminal-mirror-acceptor")
        acceptorThread.isDaemon = true
        acceptorThread.start()
    }

    fun broadcastFrame(frameData: ByteArray) {
        if (frameData.isEmpty()) return
        val frame = encodeWebSocketBinaryFrame(frameData)
        synchronized(sending) { clientSockets.forEach { send(frame, it) } }
    }

    private fun send(frame: ByteArray, client: Socket) {
        try {
            client.getOutputStream().apply {
                write(frame)
                flush()
            }
        } catch (_: java.io.IOException) {
            runCatching { client.close() }
            clientSockets.remove(client)
        }
    }

    fun receiveInput(): InputStream = pipedInput

    /** Where the mirror listens, once started. */
    val address: InetSocketAddress? get() = serverSocket?.localSocketAddress as? InetSocketAddress

    fun disconnectAll() {
        clientSockets.forEach { runCatching { it.close() } }
        clientSockets.clear()
    }

    fun stop() {
        running.set(false)
        try { serverSocket?.close() } catch (_: Exception) {}
        disconnectAll()
        try { pipedOutput.close() } catch (_: Exception) {}
    }

    private fun handleClient(socket: Socket) {
        val clientThread = Thread({
            try {
                val input = socket.getInputStream()
                val output = socket.getOutputStream()

                if (performHandshake(socket, input, output)) {
                    val buffer = ByteArray(4096)
                    while (running.get() && !socket.isClosed) {
                        val firstByte = input.read()
                        if (firstByte == -1) break

                        val opcode = firstByte and 0x0F
                        if (opcode == 0x08) { // Close frame
                            break
                        }

                        val secondByte = input.read()
                        if (secondByte == -1) break
                        val isMasked = (secondByte and 0x80) != 0
                        var payloadLen = (secondByte and 0x7F).toLong()

                        if (payloadLen == 126L) {
                            val b1 = input.read()
                            val b2 = input.read()
                            payloadLen = ((b1 shl 8) or b2).toLong()
                        } else if (payloadLen == 127L) {
                            var len = 0L
                            for (i in 0 until 8) {
                                len = (len shl 8) or (input.read().toLong() and 0xFF)
                            }
                            payloadLen = len
                        }

                        if (payloadLen !in 0L..MAX_MESSAGE) break
                        val mask = ByteArray(4)
                        if (isMasked) {
                            input.readNBytes(mask, 0, 4)
                        }

                        val payload = ByteArray(payloadLen.toInt())
                        var readSoFar = 0
                        while (readSoFar < payload.size) {
                            val count = input.read(payload, readSoFar, payload.size - readSoFar)
                            if (count == -1) break
                            readSoFar += count
                        }

                        if (isMasked) {
                            for (i in 0 until readSoFar) {
                                payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
                            }
                        }

                        // Pipe client keystrokes directly into engine input stream
                        if (readSoFar > 0 && opcode <= 0x02) {
                            pipedOutput.write(payload, 0, readSoFar)
                            pipedOutput.flush()
                        }
                    }
                }
            } catch (_: Exception) {
                // Client disconnected
            } finally {
                try { socket.close() } catch (_: Exception) {}
                clientSockets.remove(socket)
            }
        }, "atropos-mirror-client-${socket.port}")
        clientThread.isDaemon = true
        clientThread.start()
    }

    private fun performHandshake(socket: Socket, input: InputStream, output: OutputStream): Boolean {
        val headers = readHeaders(input) ?: return false
        val secKey = headers["sec-websocket-key"] ?: return false
        if (!fromThisDevice(headers["origin"])) {
            output.write("HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(Charsets.UTF_8))
            output.flush()
            return false
        }

        val magic = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
        val digest = MessageDigest.getInstance("SHA-1")
        val hash = digest.digest((secKey + magic).toByteArray(Charsets.UTF_8))
        val accept = Base64.getEncoder().encodeToString(hash)

        val response = "HTTP/1.1 101 Switching Protocols\r\n" +
            "Upgrade: websocket\r\n" +
            "Connection: Upgrade\r\n" +
            "Sec-WebSocket-Accept: $accept\r\n\r\n"

        // Not before this point: until now it isn't known whether this client may watch. The lock keeps output
        // that is shown from here on from being missed or sent ahead of the answer.
        synchronized(sending) {
            output.write(response.toByteArray(Charsets.UTF_8))
            output.flush()
            clientSockets.add(socket)
        }
        return true
    }

    /** Reads up to the blank line and no further: what follows already belongs to the first message. */
    private fun readHeaders(input: InputStream): Map<String, String>? {
        val text = StringBuilder()
        while (!text.endsWith("\r\n\r\n")) {
            val next = input.read()
            if (next == -1 || text.length >= MAX_HEADERS) return null
            text.append(next.toChar())
        }
        return text.lines().drop(1).filter { ':' in it }
            .associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim() }
    }

    /** A browser names the page that asks. Any page on the web can reach this port, so others are refused. */
    private fun fromThisDevice(origin: String?): Boolean =
        origin == null || runCatching { URI(origin).host }.getOrNull() in setOf("127.0.0.1", "localhost", "[::1]")

    private fun encodeWebSocketBinaryFrame(data: ByteArray): ByteArray {
        val len = data.size
        return when {
            len <= 125 -> {
                val header = byteArrayOf(0x82.toByte(), len.toByte())
                header + data
            }
            len <= 65535 -> {
                val header = byteArrayOf(
                    0x82.toByte(),
                    126.toByte(),
                    ((len shr 8) and 0xFF).toByte(),
                    (len and 0xFF).toByte()
                )
                header + data
            }
            else -> {
                val header = ByteArray(10)
                header[0] = 0x82.toByte()
                header[1] = 127.toByte()
                var temp = len.toLong()
                for (i in 9 downTo 2) {
                    header[i] = (temp and 0xFF).toByte()
                    temp = temp shr 8
                }
                header + data
            }
        }
    }

    private companion object {
        const val MAX_MESSAGE = 65_536L
        const val MAX_HEADERS = 16_384
    }
}

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.bridge.ipc

import atropos.core.verification.charter.Charter
import java.net.ConnectException
import java.net.InetAddress
import java.net.Socket
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@Charter(
    id = "CH-packet-terminal-01",
    guards = ["SD12-AF-09"],
    statement = "If a packet starts with a type byte, then both ends read the same type from it, and a stopped server takes no connections.",
    hit = "Each of the four type bytes maps to its type and back; after shutdown a connection is refused.",
    miss = "Input is read as output, or a stopped server still answers.",
    reviewBy = "2027-06-23"
)
class TerminalMirrorSocketServerTest {

    @Test
    fun `frame types have correct binary opcodes`() {
        assertEquals(0x01.toByte(), IpcFrameType.OUTPUT.opcode)
        assertEquals(0x02.toByte(), IpcFrameType.INPUT.opcode)
        assertEquals(0x03.toByte(), IpcFrameType.RESIZE.opcode)
        assertEquals(0x00.toByte(), IpcFrameType.PING.opcode)

        assertEquals(IpcFrameType.OUTPUT, IpcFrameType.fromOpcode(0x01.toByte()))
        assertEquals(IpcFrameType.INPUT, IpcFrameType.fromOpcode(0x02.toByte()))
        assertEquals(IpcFrameType.RESIZE, IpcFrameType.fromOpcode(0x03.toByte()))
        assertEquals(IpcFrameType.PING, IpcFrameType.fromOpcode(0x00.toByte()))
    }

    @Test
    fun `nobody can connect after shutdown`() {
        val server = PacketTerminalServer(bindPort = 18788)
        server.startListening()
        Socket(InetAddress.getLoopbackAddress(), 18788).close()

        server.shutdown()

        assertFailsWith<ConnectException> { Socket(InetAddress.getLoopbackAddress(), 18788).close() }
    }
}

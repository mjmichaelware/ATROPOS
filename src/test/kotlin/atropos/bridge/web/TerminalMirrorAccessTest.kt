/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.bridge.web

import atropos.cli.ui.TerminalOutputTap
import atropos.core.verification.charter.Charter
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@Charter(
    id = "CH-terminal-mirror-01",
    guards = ["SD12-AF-02"],
    statement = "If a browser on this device watches, then it gets exactly the bytes the terminal shows, and nobody else gets any.",
    hit = "A page from this device receives the output in order; a page from another site is refused and receives nothing.",
    miss = "A foreign web page or another device can read the terminal.",
    reviewBy = "2027-06-23"
)
class TerminalMirrorAccessTest {
    private val mirror = TerminalMirrorSocketServer(0).apply { start() }
    private val feed = TerminalMirrorFeed(send = mirror::broadcastFrame, onLost = mirror::disconnectAll)
    private val watching = TerminalOutputTap.watch(feed::offer)

    @AfterTest
    fun close() {
        watching.close()
        feed.close()
        mirror.stop()
    }

    @Test
    fun only_this_device_can_reach_it() {
        assertTrue(mirror.address!!.address.isLoopbackAddress)
    }

    @Test
    fun a_page_on_this_device_gets_what_the_terminal_shows() {
        val shown = ByteArrayOutputStream()
        val terminal = TerminalOutputTap.over(shown)
        connect("http://localhost:3000").use { browser ->
            assertTrue(answer(browser.getInputStream()).startsWith("HTTP/1.1 101"))

            terminal.write("\u001B[32mgreen\u001B[0m\n".toByteArray())
            terminal.write("x".repeat(300).toByteArray())
            terminal.write(7)

            val received = ByteArrayOutputStream()
            while (received.size() < shown.size()) received.write(message(browser.getInputStream()))
            assertContentEquals(shown.toByteArray(), received.toByteArray())
        }
    }

    @Test
    fun a_page_from_another_site_gets_nothing() {
        connect("https://elsewhere.example").use { page ->
            assertTrue(answer(page.getInputStream()).startsWith("HTTP/1.1 403"))
            mirror.broadcastFrame("private".toByteArray())

            assertEquals(-1, page.getInputStream().read())
        }
    }

    @Test
    fun a_browser_that_stops_reading_never_holds_up_the_terminal() {
        val stuck = CountDownLatch(1)
        val lost = AtomicInteger()
        TerminalMirrorFeed(send = { stuck.await() }, onLost = { lost.incrementAndGet() }, capacity = 2).use { slow ->
            repeat(10) { slow.offer(byteArrayOf(1)) }

            assertTrue(lost.get() > 0)
        }
        stuck.countDown()
    }

    private fun connect(origin: String): Socket =
        Socket(mirror.address!!.address, mirror.address!!.port).apply {
            soTimeout = 10_000
            val request = "GET / HTTP/1.1\r\nHost: 127.0.0.1\r\nOrigin: $origin\r\nSec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n\r\n"
            getOutputStream().write(request.toByteArray())
        }

    private fun answer(input: InputStream): String = buildString {
        while (!endsWith("\r\n\r\n")) append(input.read().also { check(it >= 0) { "closed after: ${this}" } }.toChar())
    }

    private fun message(input: InputStream): ByteArray {
        assertEquals(0x82, input.read())
        val short = input.read()
        val size = if (short == 126) (input.read() shl 8) or input.read() else short
        return input.readNBytes(size)
    }
}

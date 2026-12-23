/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.bridge.http

import atropos.core.verification.charter.Charter
import java.net.InetAddress
import java.net.Socket
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

@Charter(
    id = "CH-local-caller-01",
    guards = ["SD12-AF-08"],
    statement = "If no password is set, then the bridge answers programs and pages on this device and refuses every other website.",
    hit = "A page from localhost and a program get an answer; a page from another site is refused, also when it asks for the terminal.",
    miss = "A website the owner has open in a browser gets a shell on their device.",
    reviewBy = "2027-06-23"
)
class LocalCallerTest {
    private val bridge = EngineHttpServer(port = 0).apply { check(start()) { "bridge did not start: ${lastError()}" } }

    @AfterTest
    fun stop() = bridge.stop()

    @Test
    fun another_website_gets_no_terminal() {
        assertEquals(403, statusOf("/v1/terminal", "Origin: https://elsewhere.example", *upgrade))
    }

    @Test
    fun another_website_gets_no_answer() {
        assertEquals(403, statusOf("/v1/health", "Origin: https://elsewhere.example"))
        assertEquals(403, statusOf("/v1/health", "Origin: http://localhost.elsewhere.example"))
        assertEquals(403, statusOf("/v1/health", "Origin: null"))
    }

    @Test
    fun a_website_that_points_its_name_here_gets_no_answer() {
        assertEquals(403, statusOf("/v1/health", host = "elsewhere.example:4317"))
    }

    @Test
    fun programs_and_pages_on_this_device_get_an_answer() {
        // This bridge has no routes, so 404 means the request was let in.
        assertEquals(404, statusOf("/v1/health"))
        assertEquals(404, statusOf("/v1/health", "Origin: http://localhost:3000"))
        assertEquals(404, statusOf("/v1/health", "Origin: http://127.0.0.1:3000", host = "[::1]:4317"))
    }

    @Test
    fun the_password_lets_a_page_from_elsewhere_in() {
        val request = HttpRequest(
            "GET", "/v1/health", emptyMap(),
            mapOf("origin" to "https://elsewhere.example", "authorization" to "Bearer test-password"), ""
        )

        assertEquals(null, HttpRequestAuthenticator("test-password").authorize(request))
        assertEquals(403, HttpRequestAuthenticator(null).authorize(request)?.status)
    }

    private val upgrade = arrayOf(
        "Upgrade: websocket", "Connection: Upgrade", "Sec-WebSocket-Version: 13", "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ=="
    )

    private fun statusOf(path: String, vararg headers: String, host: String = "127.0.0.1:4317"): Int =
        Socket(InetAddress.getLoopbackAddress(), bridge.boundPort()!!).use { client ->
            client.soTimeout = 10_000
            val lines = listOf("GET $path HTTP/1.1", "Host: $host") + headers
            client.getOutputStream().write((lines.joinToString("\r\n") + "\r\n\r\n").toByteArray())
            client.getInputStream().bufferedReader().readLine().split(' ')[1].toInt()
        }
}

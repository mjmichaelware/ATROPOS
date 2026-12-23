/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.bridge.http

import java.net.URI

/**
 * Tells a page on this device from one elsewhere. A browser lets any website it has open call a port on this
 * device, so arriving here proves nothing; the headers the browser itself writes do.
 */
object LocalCaller {
    private val names = setOf("localhost", "127.0.0.1", "[::1]")
    private val numeric = Regex("""[0-9.]+|\[[0-9a-f:.]+]""")

    /** Programs send no origin. Browsers name the page that asks, and a page can't change that. */
    fun originIsLocal(origin: String?): Boolean = origin == null || hostOf(origin) in names

    /** A website can point its own name at this device; then the browser still sends that name as the host. */
    fun hostIsLocal(host: String?): Boolean {
        val name = hostOf("http://${host ?: return true}") ?: return false
        return name in names || numeric.matches(name)
    }

    private fun hostOf(address: String): String? = runCatching { URI(address).host?.lowercase() }.getOrNull()
}

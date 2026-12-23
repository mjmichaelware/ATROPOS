/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * Fetches a file GitHub published. GitHub answers such a request with the address of its file store,
 * so a redirect has to be followed; it is followed to GitHub's own addresses and nowhere else. No key
 * is ever sent along.
 */
class ReleaseDownload(private val ask: (URI) -> Answer = ::askOverHttps) {
    class Answer(val status: Int, val location: String?, val body: ByteArray)

    fun fetch(url: String): ByteArray {
        var address = URI.create(url)
        repeat(MAX_STEPS) {
            requirePublished(address)
            val answer = ask(address)
            if (answer.status !in REDIRECTS) {
                require(answer.status == OK) { "HTTP ${answer.status} for $address" }
                return answer.body
            }
            address = address.resolve(requireNotNull(answer.location) { "$address points nowhere" })
        }
        error("$url leads from one address to the next without end")
    }

    private fun requirePublished(address: URI) {
        val host = address.host.orEmpty().lowercase()
        require(address.scheme.equals("https", ignoreCase = true)) { "a download has to use HTTPS: $address" }
        require(host == "github.com" || host.endsWith(".githubusercontent.com")) { "$host does not belong to GitHub" }
    }

    private companion object {
        const val OK = 200
        const val MAX_STEPS = 5
        val REDIRECTS = setOf(301, 302, 303, 307, 308)
    }
}

private fun askOverHttps(address: URI): ReleaseDownload.Answer {
    val response = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NEVER)
        .connectTimeout(Duration.ofSeconds(30))
        .build()
        .send(
            HttpRequest.newBuilder(address).timeout(Duration.ofMinutes(5)).GET().build(),
            HttpResponse.BodyHandlers.ofInputStream()
        )
    val body = response.body().use { it.readNBytes(MAX_DOWNLOAD_BYTES + 1) }
    require(body.size <= MAX_DOWNLOAD_BYTES) { "the download exceeded $MAX_DOWNLOAD_BYTES bytes" }
    return ReleaseDownload.Answer(response.statusCode(), response.headers().firstValue("Location").orElse(null), body)
}

private const val MAX_DOWNLOAD_BYTES = 128 * 1024 * 1024

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.ops

import atropos.core.supremacy.OpenCoreAirGapController
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import org.json.JSONObject

data class HttpAnswer(val status: Int, val body: String) {
    val ok: Boolean get() = status in 200..299

    /** The answer as JSON; empty when it is not. */
    fun json(): JSONObject = runCatching { JSONObject(body) }.getOrDefault(JSONObject())
}

/** The requests a hosting service needs. Refused where ATROPOS runs without a network. */
class DeploymentHttp(
    private val client: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(15))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build()
) {
    fun get(url: String, token: String? = null): HttpAnswer = send(request(url, token).GET().build())

    fun post(url: String, token: String, contentType: String, body: ByteArray, headers: Map<String, String> = emptyMap()): HttpAnswer {
        val request = request(url, token).header("Content-Type", contentType)
        headers.forEach(request::header)
        return send(request.POST(HttpRequest.BodyPublishers.ofByteArray(body)).build())
    }

    private fun request(url: String, token: String?): HttpRequest.Builder {
        val target = URI(url)
        OpenCoreAirGapController.assertNetworkCallPermitted(target)
        val builder = HttpRequest.newBuilder(target).timeout(Duration.ofSeconds(120))
        return if (token == null) builder else builder.header("Authorization", "Bearer $token")
    }

    private fun send(request: HttpRequest): HttpAnswer {
        val answer = client.send(request, HttpResponse.BodyHandlers.ofString())
        return HttpAnswer(answer.statusCode(), answer.body())
    }
}

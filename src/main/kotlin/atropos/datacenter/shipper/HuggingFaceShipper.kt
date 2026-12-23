package atropos.datacenter.shipper

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.Base64
import org.json.JSONObject

/**
 * The one sender to Hugging Face. Each batch is committed as its own file and appended to the whole
 * history in the same commit. Soft-Fail Network Law: a failure is an answer, never an exception.
 */
class HuggingFaceShipper(
    private val repoId: String = System.getenv("ATROPOS_HF_DATASET_REPO") ?: "mjmichaelware/Atropos-Dopamine",
    private val apiKey: String = System.getenv("HUGGINGFACE_API_KEY")
        ?: System.getenv("HF_TOKEN") ?: System.getenv("HUGGINGFACE_HUB_TOKEN") ?: "",
    private val hub: String = "https://huggingface.co",
    private val firstWaitMillis: Long = 1000
) {
    private val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()

    fun streamBatch(records: List<Map<String, Any?>>): Boolean {
        if (records.isEmpty()) return true
        val batchId = System.currentTimeMillis()
        return ship(
            path = "telemetry/stream_$batchId.jsonl",
            lines = records.joinToString("\n") { JSONObject(it).toString() },
            summary = "Atropos Dopamine Telemetry Stream Batch $batchId"
        )
    }

    /** True once Hugging Face has accepted [lines], one JSON record each. Nothing is sent without a key. */
    fun ship(path: String, lines: String, summary: String): Boolean {
        if (apiKey.isBlank()) return false
        return try {
            val history = currentHistory() ?: return false
            val updated = listOf(history.trimEnd(), lines.trim()).filter { it.isNotEmpty() }.joinToString("\n", postfix = "\n")
            val body = listOf(
                JSONObject().put("key", "header").put("value", JSONObject().put("summary", summary)),
                file(path, lines.trim() + "\n"),
                file(HISTORY, updated)
            ).joinToString("\n", postfix = "\n")
            commit(body)
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        } catch (_: Exception) {
            false
        }
    }

    private fun commit(body: String): Boolean {
        var wait = firstWaitMillis
        repeat(ATTEMPTS) { attempt ->
            val request = authorized("api/datasets/$repoId/commit/main")
                .header("Content-Type", "application/x-ndjson")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build()
            val status = client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode()
            if (status in 200..299) return true
            if (status != TOO_MANY_REQUESTS || attempt == ATTEMPTS - 1) return false
            Thread.sleep(wait)
            wait = (wait * 2).coerceAtMost(MAX_WAIT_MILLIS)
        }
        return false
    }

    /** Empty when there is no history yet; null when it could not be read and so must not be replaced. */
    private fun currentHistory(): String? {
        val response = client.send(
            authorized("datasets/$repoId/raw/main/$HISTORY").GET().build(),
            HttpResponse.BodyHandlers.ofString()
        )
        return when {
            response.statusCode() == NOT_FOUND -> ""
            response.statusCode() !in 200..299 -> null
            // A large file comes back as a pointer to its content, not as the content.
            response.body().startsWith("version https://git-lfs") -> null
            else -> response.body()
        }
    }

    private fun authorized(path: String): HttpRequest.Builder =
        HttpRequest.newBuilder(URI.create("$hub/$path")).timeout(Duration.ofSeconds(60)).header("Authorization", "Bearer $apiKey")

    private fun file(path: String, content: String): JSONObject = JSONObject()
        .put("key", "file")
        .put(
            "value",
            JSONObject()
                .put("content", Base64.getEncoder().encodeToString(content.toByteArray(Charsets.UTF_8)))
                .put("path", path)
                .put("encoding", "base64")
        )

    private companion object {
        const val HISTORY = "telemetry/telemetry.jsonl"
        const val ATTEMPTS = 3
        const val MAX_WAIT_MILLIS = 30_000L
        const val NOT_FOUND = 404
        const val TOO_MANY_REQUESTS = 429
    }
}

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.provider

import org.json.JSONArray
import org.json.JSONObject

/** What a provider sent back: the model's words, and whether it ran out of room before it was done. */
data class ProviderAnswer(val text: String, val cutOff: Boolean)

/**
 * Finds the model's words in each provider's own envelope. A reply without any is a blank answer:
 * handing on the envelope itself would put an error page into somebody's source file.
 */
object ProviderAnswerReader {
    private val NO_ANSWER = ProviderAnswer("", cutOff = false)
    private val OUT_OF_ROOM = setOf("length", "max_tokens", "model_length", "model_context_window_exceeded")

    /** [room] is the number of tokens that was asked for; some providers only say how many were used. */
    fun read(raw: String, schema: ProviderNativeSchema, room: Int = 0): ProviderAnswer {
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return NO_ANSWER
        return when (schema) {
            ProviderNativeSchema.OPENAI_COMPATIBLE, ProviderNativeSchema.OPENROUTER -> chat(root)
            ProviderNativeSchema.CLOUDFLARE_AI -> cloudflare(root.optJSONObject("result") ?: root, room)
            ProviderNativeSchema.ANTHROPIC_MESSAGES -> answer(root.opt("content"), root.optString("stop_reason"))
            ProviderNativeSchema.OLLAMA_GENERATE -> answer(root.opt("response"), root.optString("done_reason"))
            ProviderNativeSchema.GEMINI_REST -> {
                val candidate = root.optJSONArray("candidates")?.optJSONObject(0) ?: return NO_ANSWER
                answer(candidate.optJSONObject("content")?.opt("parts"), candidate.optString("finishReason"))
            }
        }
    }

    private fun chat(root: JSONObject): ProviderAnswer {
        val choice = root.optJSONArray("choices")?.optJSONObject(0) ?: return NO_ANSWER
        return answer(choice.optJSONObject("message")?.opt("content"), choice.optString("finish_reason"))
    }

    private fun cloudflare(result: JSONObject, room: Int): ProviderAnswer {
        if (!result.has("response")) return chat(result)
        val used = result.optJSONObject("usage")?.optInt("completion_tokens") ?: 0
        val read = answer(result.opt("response"), result.optString("finish_reason"))
        return read.copy(cutOff = read.cutOff || room in 1..used)
    }

    private fun answer(content: Any?, ending: String): ProviderAnswer =
        ProviderAnswer(spoken(content).trim(), cutOff = ending.lowercase() in OUT_OF_ROOM)

    /** Plain text, or a list of parts of which some are the model thinking aloud. */
    private fun spoken(content: Any?): String = when (content) {
        is String -> content
        is JSONArray -> (0 until content.length()).mapNotNull { content.optJSONObject(it) }
            .filterNot { it.optBoolean("thought") }
            .joinToString("") { it.optString("text") }
        else -> ""
    }
}

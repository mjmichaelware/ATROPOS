/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.provider

import atropos.core.verification.charter.Charter
import kotlin.test.Test
import kotlin.test.assertEquals
import org.json.JSONObject

@Charter(
    id = "CH-provider-answer-01",
    guards = ["SD12-AF-02"],
    statement = "If a provider replies, then only the model's own words are read from it, together with whether the model was stopped early.",
    hit = "Every provider's reply gives its text and says when it was cut off.",
    miss = "A reply without an answer is passed on as if the model had said it, or a cut answer counts as finished.",
    reviewBy = "2027-06-23"
)
class ProviderAnswerReaderTest {
    /** One reply per provider, as each of them writes it. */
    private fun reply(schema: ProviderNativeSchema, text: String, ending: String): String {
        val words = JSONObject.quote(text)
        return when (schema) {
            ProviderNativeSchema.OPENAI_COMPATIBLE, ProviderNativeSchema.OPENROUTER ->
                """{"choices":[{"message":{"role":"assistant","content":$words},"finish_reason":"$ending"}]}"""
            ProviderNativeSchema.GEMINI_REST ->
                """{"candidates":[{"content":{"parts":[{"text":"Let me think.","thought":true},{"text":$words}]},"finishReason":"$ending"}]}"""
            ProviderNativeSchema.ANTHROPIC_MESSAGES ->
                """{"content":[{"type":"thinking","thinking":"Let me think."},{"type":"text","text":$words}],"stop_reason":"$ending"}"""
            ProviderNativeSchema.CLOUDFLARE_AI ->
                """{"success":true,"result":{"choices":[{"message":{"content":$words},"finish_reason":"$ending"}]}}"""
            ProviderNativeSchema.OLLAMA_GENERATE -> """{"model":"m","response":$words,"done":true,"done_reason":"$ending"}"""
        }
    }

    private val endings = mapOf(
        ProviderNativeSchema.OPENAI_COMPATIBLE to ("stop" to "length"),
        ProviderNativeSchema.OPENROUTER to ("stop" to "length"),
        ProviderNativeSchema.CLOUDFLARE_AI to ("stop" to "length"),
        ProviderNativeSchema.OLLAMA_GENERATE to ("stop" to "length"),
        ProviderNativeSchema.GEMINI_REST to ("STOP" to "MAX_TOKENS"),
        ProviderNativeSchema.ANTHROPIC_MESSAGES to ("end_turn" to "max_tokens")
    )

    @Test
    fun `the words and the ending are read from every provider's reply`() {
        val text = "fun main() {\n    println(\"hi\")\n}"
        assertEquals(ProviderNativeSchema.entries.toSet(), endings.keys)
        endings.forEach { (schema, ending) ->
            assertEquals(ProviderAnswer(text, cutOff = false), ProviderAnswerReader.read(reply(schema, text, ending.first), schema), "$schema")
            assertEquals(ProviderAnswer(text, cutOff = true), ProviderAnswerReader.read(reply(schema, text, ending.second), schema), "$schema")
        }
    }

    @Test
    fun `a reply that only counts tokens is cut off when it used them all`() {
        val raw = """{"result":{"response":"half of it","usage":{"completion_tokens":256}},"success":true}"""
        assertEquals(ProviderAnswer("half of it", cutOff = true), ProviderAnswerReader.read(raw, ProviderNativeSchema.CLOUDFLARE_AI, room = 256))
        assertEquals(ProviderAnswer("half of it", cutOff = false), ProviderAnswerReader.read(raw, ProviderNativeSchema.CLOUDFLARE_AI, room = 2048))
    }

    @Test
    fun `an answer in several parts is put together`() {
        val gemini = """{"candidates":[{"content":{"parts":[{"text":"one "},{"text":"two"}]},"finishReason":"STOP"}]}"""
        assertEquals("one two", ProviderAnswerReader.read(gemini, ProviderNativeSchema.GEMINI_REST).text)
        val mistral = """{"choices":[{"message":{"content":[{"type":"thinking","thinking":[]},{"type":"text","text":"one"}]},"finish_reason":"stop"}]}"""
        assertEquals("one", ProviderAnswerReader.read(mistral, ProviderNativeSchema.OPENAI_COMPATIBLE).text)
    }

    @Test
    fun `a reply without an answer is blank`() {
        val replies = listOf(
            "", "<html><body>Sign in to the network</body></html>", "{}", """{"error":{"message":"no"}}""",
            """{"candidates":[{"finishReason":"SAFETY"}]}""", """{"choices":[{"message":{"content":null},"finish_reason":"stop"}]}""",
            """{"content":[]}""", """{"response":""}"""
        )
        ProviderNativeSchema.entries.forEach { schema ->
            replies.forEach { raw -> assertEquals("", ProviderAnswerReader.read(raw, schema).text, "$schema $raw") }
        }
    }
}

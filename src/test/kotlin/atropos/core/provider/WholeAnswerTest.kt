/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.provider

import atropos.core.verification.charter.Charter
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import org.json.JSONObject

@Charter(
    id = "CH-whole-answer-01",
    guards = ["SD12-AF-02"],
    statement = "If an answer does not fit, then it is asked for again with more room until it is whole, and otherwise it is a failure.",
    hit = "A long answer from a local server comes back complete, and one that never ends is refused.",
    miss = "Half of a file is handed on as the whole file, or the start of a long question is lost without a word.",
    reviewBy = "2027-06-23"
)
class WholeAnswerTest {
    /** What the stand-in model would say if it were never stopped, one word to a token. */
    private var speech: Sequence<String> = emptySequence()
    private val asked = mutableListOf<JSONObject>()
    private lateinit var server: HttpServer

    /** Behaves like a local Ollama: stops at num_predict, and refuses what does not fit in num_ctx only when told to. */
    @BeforeTest
    fun startServer() {
        ProviderTokenBudgeter.reset()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/generate") { exchange ->
            val request = JSONObject(exchange.requestBody.readBytes().toString(Charsets.UTF_8))
            asked += request
            val options = request.getJSONObject("options")
            val tokens = (request.getString("prompt").length + request.optString("system").length) / 4
            val room = options.getInt("num_predict")
            val tooLong = tokens + room > options.getInt("num_ctx") && !request.getBoolean("truncate")
            val words = speech.take(room + 1).toList()
            val body = JSONObject()
            if (tooLong) {
                body.put("error", "the input length exceeds the context length")
            } else {
                body.put("response", words.take(room).joinToString(" ")).put("done", true)
                body.put("done_reason", if (words.size > room) "length" else "stop")
            }
            val reply = body.toString().toByteArray()
            exchange.sendResponseHeaders(if (tooLong) 400 else 200, reply.size.toLong())
            exchange.responseBody.use { it.write(reply) }
        }
        server.start()
    }

    @AfterTest
    fun stopServer() {
        server.stop(0)
        ProviderTokenBudgeter.reset()
    }

    private fun ask(prompt: String = "Write it.", context: String = ""): UniversalExecutionResult =
        WholeAnswer().ask("ollama") { room ->
            UniversalRequestAdapter.translate("ollama", prompt, context, modelOverride = "stand-in", maxTokens = room)
                .copy(endpoint = "http://127.0.0.1:${server.address.port}/api/generate")
        }

    private fun words(count: Int): Sequence<String> = generateSequence(1) { it + 1 }.map { "w$it" }.take(count)

    @Test
    fun `an answer that fits is asked for once`() {
        speech = words(100)
        assertEquals(speech.joinToString(" "), assertIs<UniversalExecutionResult.Success>(ask()).text)
        assertEquals(1, asked.size)
    }

    @Test
    fun `an answer that does not fit is asked for again and comes back whole`() {
        speech = words(6_000)
        val answer = assertIs<UniversalExecutionResult.Success>(ask())
        assertEquals(speech.joinToString(" "), answer.text)
        assertFalse(answer.cutOff)
        assertEquals(2, asked.size)
    }

    @Test
    fun `an answer that never ends is a failure`() {
        speech = generateSequence("again") { it }
        val failure = assertIs<UniversalExecutionResult.Failure>(ask())
        assertTrue("before its answer was finished" in failure.message, failure.message)
        assertEquals(UniversalErrorCategory.CONTEXT_EXCEEDED, UniversalErrorParser.parse(failure.message).category)
        val rooms = asked.map { it.getJSONObject("options").getInt("num_predict") }
        assertEquals(rooms.sorted().distinct(), rooms)
    }

    @Test
    fun `a long question gets a window it fits in`() {
        speech = words(3)
        listOf(1_000, 60_000, 200_000).forEach { length ->
            assertIs<UniversalExecutionResult.Success>(ask(prompt = "word ".repeat(length / 5), context = "more ".repeat(length / 5)), "$length")
        }
    }

    @Test
    fun `a question larger than the owner's limit is refused instead of shortened`() {
        assertEquals(8_192, ProviderContextWindow.localWindow("short", 2_048, most = 131_072))
        assertEquals(16_384, ProviderContextWindow.localWindow("p".repeat(30_000), 2_048, most = 16_384))
        assertEquals(4_096, ProviderContextWindow.localWindow("p".repeat(30_000), 2_048, most = 4_096))
        speech = words(3)
        assertIs<UniversalExecutionResult.Failure>(ask(prompt = "word ".repeat(180_000)))
    }
}

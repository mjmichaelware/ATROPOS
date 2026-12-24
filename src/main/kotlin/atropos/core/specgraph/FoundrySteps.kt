/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.specgraph

import atropos.core.interrupt.RunBoundary
import atropos.core.orchestration.WaveAnswer
import atropos.core.policy.BoundedProcessRunner
import atropos.core.policy.SecretEnvironment
import atropos.core.thinking.Narrate
import java.nio.file.Files
import java.nio.file.Path
import org.json.JSONArray
import org.json.JSONObject

/** Nobody understood the text, or only part of it. The reason is for the operator. */
class DocumentNotRead(reason: String) : IllegalStateException(reason)

/**
 * Runs the Foundry's reader one step at a time. The Foundry decides what has to be asked and whether
 * an answer holds up; [seats] answer. Every answer is locked by the Foundry in the answers folder,
 * so a run that was stopped goes on where it was, and the same text is never read twice.
 */
class FoundrySteps(
    private val seats: ReaderSeats,
    private val foundry: () -> Path? = { FoundryLocation.find() },
    private val python: String = "python3",
    private val processes: BoundedProcessRunner = BoundedProcessRunner(),
    private val boundary: () -> RunBoundary = { RunBoundary("reading") }
) {
    private data class Open(val key: String, val seat: String, val prompt: String, val notBy: Set<String>)

    /** The result of [what] (`read` or `complete`) as the Foundry wrote it, or [DocumentNotRead]. */
    fun run(what: String, sources: List<Path>, work: Path, answers: Path, built: Path? = null): JSONObject {
        val root = foundry() ?: throw DocumentNotRead("the Foundry was not found; SPECGRAPH_ROOT can name its folder")
        Files.createDirectories(work)
        val questions = work.resolve("questions.json")
        val replies = work.resolve("replies.json")
        val result = work.resolve("result.json")
        val command = listOf(python, "-S", "-B", "-m", "specgraph_foundry.reader", what, "--source") + sources.map(Path::toString) +
            listOf("--answers", "$answers", "--questions", "$questions", "--out", "$result") +
            (built?.let { listOf("--built", "$it") } ?: emptyList())
        if (command.size > MOST_ARGUMENTS) throw DocumentNotRead("${sources.size} documents are too many for one check")
        listOf(replies, result).forEach(Files::deleteIfExists)

        val stops = boundary()
        var asked = emptySet<String>()
        var silence: String? = null
        var again = 0
        while (true) {
            val step = processes.run(
                command = if (Files.exists(replies)) command + listOf("--replies", "$replies") else command,
                directory = root,
                timeoutMillis = STEP_MILLIS,
                maxOutputBytes = MOST_OUTPUT_BYTES,
                maxOutputLines = MOST_OUTPUT_LINES,
                environment = mapOf("PYTHONPATH" to "${root.resolve("src")}"),
                removeEnvironmentKeys = SecretEnvironment.keys()
            )
            Files.deleteIfExists(replies)
            when (step.exitCode) {
                DONE -> return JSONObject(Files.readString(result))
                ASKS -> {
                    silence?.let { throw DocumentNotRead(it) }
                    val open = read(questions)
                    val keys = open.map { it.key }.toSet()
                    if (keys == asked) throw DocumentNotRead("${keys.size} questions got no usable answer")
                    asked = keys
                    silence = answer(open, replies, stops)
                }
                UNUSABLE -> {
                    val why = step.stderr.trim().ifBlank { "part of the text got no usable answer" }
                    if (++again >= TRIES) throw DocumentNotRead(why)
                    Narrate.atomize.trouble(why, "asking again")
                    asked = emptySet()
                }
                else -> throw DocumentNotRead(
                    step.launchError?.let { "$python could not be started: $it" }
                        ?: "the reader stopped (${step.exitCode ?: "time limit or stop"}): ${step.stderr.trim().takeLast(MOST_SHOWN)}"
                )
            }
        }
    }

    /** Writes down every reply there was, and returns why somebody stayed silent, if anybody did. */
    private fun answer(open: List<Open>, replies: Path, stops: RunBoundary): String? {
        Narrate.atomize.counted("questions to answer", open.size)
        val given = JSONObject()
        var silence: String? = null
        for ((index, question) in open.withIndex()) {
            silence = stops.stop("question ${index + 1} of ${open.size}")
            if (silence != null) break
            Narrate.atomize.item(index + 1, open.size, question.key.take(12), "asking the ${question.seat}")
            when (val answer = seats.ask(question.seat, WithoutKeys.shown(question.prompt), question.notBy)) {
                is WaveAnswer.Text -> given.put(question.key, JSONObject().put("author", answer.author).put("text", answer.text))
                is WaveAnswer.Unavailable -> silence = answer.reason
            }
            if (silence != null) break
        }
        Files.writeString(replies, given.toString())
        return silence
    }

    private fun read(questions: Path): List<Open> {
        val open = JSONArray(Files.readString(questions))
        return (0 until open.length()).map(open::getJSONObject).map { entry ->
            Open(entry.getString("key"), entry.getString("seat"), entry.getString("prompt"), entry.texts("not_by").toSet())
        }
    }

    private companion object {
        const val DONE = 0
        const val ASKS = 3
        const val UNUSABLE = 4
        const val TRIES = 2
        const val MOST_ARGUMENTS = 60
        const val STEP_MILLIS = 600_000L
        const val MOST_OUTPUT_BYTES = 65_536
        const val MOST_OUTPUT_LINES = 1_000
        const val MOST_SHOWN = 600
    }
}

internal fun JSONObject.texts(name: String): List<String> =
    optJSONArray(name)?.let { array -> (0 until array.length()).map(array::getString) }.orEmpty()

internal fun JSONObject.objects(name: String): List<JSONObject> =
    optJSONArray(name)?.let { array -> (0 until array.length()).map(array::getJSONObject) }.orEmpty()

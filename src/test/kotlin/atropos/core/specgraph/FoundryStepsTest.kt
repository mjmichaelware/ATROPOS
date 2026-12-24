/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.specgraph

import atropos.core.orchestration.WaveAnswer
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import org.json.JSONObject

@Charter(
    id = "CH-foundry-steps-01",
    guards = ["SD12-AF-02"],
    statement = "If the Foundry asks something, then a model gets exactly that question and the Foundry gets exactly that answer; without an answer there is no result.",
    hit = "Answers given before a silence are kept, a second try is made once, and every end without a result names its reason.",
    miss = "A result comes back that no answer stands behind, or the same question is asked for ever.",
    reviewBy = "2027-06-23"
)
class FoundryStepsTest {

    private val home: Path = Files.createTempDirectory("foundry-steps-")
    private val asked = mutableListOf<String>()

    /** A Foundry of a few lines: it asks what [script] says and ends as [script] says. */
    private fun foundry(script: String): Path {
        val root = Files.createTempDirectory(home, "foundry-")
        val reader = Files.createDirectories(root.resolve("src/specgraph_foundry/reader"))
        listOf(reader, reader.parent).forEach { Files.writeString(it.resolve("__init__.py"), "") }
        Files.writeString(
            reader.resolve("__main__.py"),
            "import json, os, sys\n" +
                "given = dict(zip(sys.argv[2::2], sys.argv[3::2]))\n" +
                "os.makedirs(given['--answers'], exist_ok=True)\n" +
                "kept = os.path.join(given['--answers'], 'kept.json')\n" +
                "known = json.load(open(kept)) if os.path.exists(kept) else {}\n" +
                "known.update(json.load(open(given['--replies'])) if '--replies' in given else {})\n" +
                "json.dump(known, open(kept, 'w'))\n" +
                "def ask(*keys):\n" +
                "    json.dump([{'key': k, 'seat': 'reader', 'prompt': 'question ' + k, 'not_by': []} for k in keys], open(given['--questions'], 'w'))\n" +
                "    sys.exit(3)\n" +
                "def done():\n" +
                "    json.dump({k: known[k]['text'] for k in known}, open(given['--out'], 'w'))\n" +
                "    sys.exit(0)\n" + script
        )
        return root
    }

    private fun run(script: String, answer: (String) -> WaveAnswer): JSONObject {
        val root = foundry(script)
        val seats = ReaderSeats { _, prompt, _ -> asked += prompt; answer(prompt) }
        return FoundrySteps(seats, { root }).run("read", listOf(home.resolve("text.txt")), home.resolve("work"), home.resolve("answers"))
    }

    private fun refusal(script: String, answer: (String) -> WaveAnswer = { WaveAnswer.Text("somebody", "yes") }): String =
        assertFailsWith<DocumentNotRead> { run(script, answer) }.message.orEmpty()

    private val asksTwo = "missing = [k for k in ('a', 'b') if k not in known]\nask(*missing) if missing else done()\n"

    @Test
    fun `every question gets its own answer, letter by letter`() {
        val result = run(asksTwo) { WaveAnswer.Text("somebody", "$it: \"ja\"\t\\n ¦ ü") }
        assertEquals(listOf("question a", "question b"), asked)
        assertEquals("question a: \"ja\"\t\\n ¦ ü", result.getString("a"))
        assertEquals("question b: \"ja\"\t\\n ¦ ü", result.getString("b"))
    }

    @Test
    fun `what was answered before a silence is kept, and the next run asks only the rest`() {
        val script = foundry(asksTwo)
        var silent = true
        val seats = ReaderSeats { _, prompt, _ ->
            asked += prompt
            if (silent && prompt == "question b") WaveAnswer.Unavailable("everybody is out of quota") else WaveAnswer.Text("somebody", "yes")
        }
        val steps = FoundrySteps(seats, { script })
        fun read() = steps.run("read", listOf(home.resolve("text.txt")), home.resolve("work"), home.resolve("answers"))
        assertContains(assertFailsWith<DocumentNotRead> { read() }.message.orEmpty(), "out of quota")
        silent = false
        assertEquals("yes", read().getString("a"))
        assertEquals(listOf("question a", "question b", "question b"), asked)
    }

    @Test
    fun `a question that gets nowhere is not asked for ever`() {
        assertContains(refusal("ask('a')\n"), "no usable answer")
        assertEquals(1, asked.size)
    }

    @Test
    fun `a part without a usable answer is tried once more and then given up`() {
        assertContains(refusal("open(given['--answers'] + '/runs', 'a').write('x')\nsys.stderr.write('lines 3 to 9 got no usable answer')\nsys.exit(4)\n"), "lines 3 to 9")
        assertEquals("xx", Files.readString(home.resolve("answers/runs")))
    }

    @Test
    fun `an end without a result says why`() {
        assertContains(refusal("sys.exit('the text is torn')\n"), "the text is torn")
        val nowhere = FoundrySteps({ _, _, _ -> WaveAnswer.Text("somebody", "yes") }, { null })
        assertContains(
            assertFailsWith<DocumentNotRead> { nowhere.run("read", listOf(home), home.resolve("work"), home.resolve("answers")) }.message.orEmpty(),
            "Foundry was not found"
        )
        val noPython = FoundrySteps({ _, _, _ -> WaveAnswer.Text("somebody", "yes") }, { foundry("done()\n") }, python = "no-such-python")
        assertContains(
            assertFailsWith<DocumentNotRead> { noPython.run("read", listOf(home), home.resolve("work"), home.resolve("answers")) }.message.orEmpty(),
            "no-such-python"
        )
    }
}

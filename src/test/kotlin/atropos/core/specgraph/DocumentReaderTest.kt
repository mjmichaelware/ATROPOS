/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.specgraph

import atropos.core.AtroposRepoRootLocator
import atropos.core.orchestration.WaveAnswer
import atropos.core.policy.BoundedProcessRunner
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-document-reader-01",
    guards = ["SD12-AF-02"],
    statement = "If a text about anything at all is read, then its demands come back with their words and lines, and a folder can be held against them.",
    hit = "What was built is found with the words that show it, what was left out is reported missing, and reading again asks nobody.",
    miss = "Only texts about this project are understood, or something counts as built that is not there.",
    reviewBy = "2027-06-23"
)
class DocumentReaderTest {

    private val foundry: Path = AtroposRepoRootLocator.resolve().resolve("apps/specgraph-foundry")
    private val home: Path = Files.createTempDirectory("document-reader-")
    private var asked = 0

    /** The real Foundry. The model is the stand-in of its own tests, which takes a sentence with "must" as a demand. */
    private val reader = DocumentReader(home, FoundrySteps({ seat, prompt, _ ->
        asked++
        val answer = BoundedProcessRunner().run(
            command = listOf("python3", "-S", "-B", "tests/stand_in.py"),
            directory = foundry,
            timeoutMillis = 60_000,
            maxOutputBytes = 1_000_000,
            maxOutputLines = 20_000,
            environment = mapOf("PYTHONPATH" to "${foundry.resolve("src")}"),
            standardInput = prompt.toByteArray()
        )
        if (answer.exitCode == 0) WaveAnswer.Text(seat, answer.stdout) else WaveAnswer.Unavailable(answer.stderr)
    }, { foundry }))

    private val shop = "Garden shop\n\nThe till must print a receipt.\nEvery plant must show its price.\nThe shop opened in spring.\n"
    private val dance = "Der Saal ist groß.\nThe band must stop at midnight.\n"

    @Test
    fun `demands come back with their words and their lines, whatever the text is about`() {
        val reading = reader.read(shop)
        assertEquals(listOf("The till must print a receipt.", "Every plant must show its price."), reading.atoms.map { it.statement })
        assertEquals(listOf("L3-L3", "L4-L4"), reading.atoms.map { it.coordinates })
        assertTrue(reading.independent)
        assertEquals("The band must stop at midnight.", reader.read(dance).atoms.single().quote)
    }

    @Test
    fun `a text that was read once is not asked about again`() {
        val first = reader.read(shop)
        val before = asked
        assertEquals(first, reader.read(shop))
        assertTrue(before > 0)
        assertEquals(before, asked)
        assertEquals("*\n", Files.readString(home.resolve(".atropos/reader/.gitignore")))
    }

    @Test
    fun `what was built is found and what was left out is missing`() {
        val built = Files.createDirectories(home.resolve("built"))
        Files.writeString(built.resolve("till.py"), "# The till must print a receipt.\nprint(\"receipt\")\n")
        val report = reader.complete(mapOf("the plan" to shop), built)
        assertFalse(report.complete)
        val (till, price) = report.found
        assertTrue(till.kept, "$till")
        assertEquals("till.py", till.sights.first().path)
        assertEquals("missing", price.state)
        assertEquals("the plan", price.document)

        Files.writeString(built.resolve("prices.py"), "# Every plant must show its price.\n")
        assertTrue(reader.complete(mapOf("the plan" to shop), built).complete)
        Files.delete(built.resolve("till.py"))
        assertEquals(listOf("The till must print a receipt."), reader.complete(mapOf("the plan" to shop), built).open.map { it.statement })
    }

    @Test
    fun `nothing to read and nothing to check end with the reason`() {
        assertContains(assertFailsWith<DocumentNotRead> { reader.read(" \n") }.message.orEmpty(), "holds no text")
        assertFailsWith<DocumentNotRead> { reader.complete(emptyMap(), home) }
        assertFailsWith<DocumentNotRead> { reader.complete(mapOf("the plan" to shop), home.resolve("nowhere")) }
        val alone = DocumentReader(home.resolve("alone"), FoundrySteps({ _, _, _ -> WaveAnswer.Unavailable("no model is set up") }, { foundry }))
        assertContains(assertFailsWith<DocumentNotRead> { alone.read(shop) }.message.orEmpty(), "no model is set up")
    }
}

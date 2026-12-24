/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.factory

import atropos.core.planning.AtomDimension
import atropos.core.specgraph.DocumentNotRead
import atropos.core.specgraph.readAtom
import atropos.core.specgraph.readingOf
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A reading on its way into a plan. */
@Charter(
    id = "CH-atomizer-01",
    guards = ["SD12-AF-02"],
    statement = "If a text becomes atoms, then somebody read it, every atom carries the words and lines it came from, and without a reader there are none.",
    hit = "A reading arrives in the plan unchanged: same demands, same order, same lines; and a text nobody could read is refused with the reason.",
    miss = "Atoms appear for a text that nobody read, or a plan is made from less than was read without a word about it.",
    reviewBy = "2027-06-23"
)
class CanonicalAtomizationTest {
    private val root: Path = Files.createTempDirectory("atomization-")
    private val fingerprint = "prompt-0123456789abcdef"

    @Test
    fun `an unknown dimension is an ordinary atom, and separators do not matter`() {
        assertEquals(AtomDimension.FUNCTIONAL_CONTRACT, CanonicalAtomRecord.dimensionOrDefault("SOMETHING_NEW"))
        assertEquals(AtomDimension.STATE_MODEL, CanonicalAtomRecord.dimensionOrDefault("state-model"))
        assertEquals(AtomDimension.STATE_MODEL, CanonicalAtomRecord.dimensionOrDefault("State Model"))
    }

    @Test
    fun `a reading arrives unchanged`() {
        val first = readAtom(1, "The till must print a receipt.", kinds = listOf("DATA"), ways = listOf("story"))
        val second = readAtom(2, "Every plant must show its price.", needs = listOf(1))
        val atomization = SpecGraphAtomizer { _, text ->
            assertEquals("the text", text)
            readingOf(first, second, questions = listOf("one is open"))
        }.atomizeToRecords(root, "the text", fingerprint)

        assertEquals(listOf(first.statement, second.statement), atomization.atoms.map { it.statement })
        assertEquals(listOf("L1-L1", "L2-L2"), atomization.atoms.map { it.sourceCoordinates })
        assertEquals(listOf(emptyList(), listOf(first.id)), atomization.atoms.map { it.dependencies })
        assertEquals("DATA_LIFECYCLE", atomization.atoms.first().dimension)
        assertEquals("story", atomization.atoms.first().confidence)
        assertContains(atomization.evidenceLine, "atom_count=2")
        assertContains(atomization.evidenceLine, "questions=1")
    }

    @Test
    fun `demands that contradict each other are left out of the plan and counted`() {
        val atomization = SpecGraphAtomizer { _, _ -> readingOf(readAtom(1, "It is red."), readAtom(2, "It is blue."), readAtom(3, "It has a door."), disputed = setOf(1, 2)) }
            .atomizeToRecords(root, "the text", fingerprint)
        assertEquals(listOf("It has a door."), atomization.atoms.map { it.statement })
        assertContains(atomization.evidenceLine, "disputed=2")
    }

    @Test
    fun `without a reader there are no atoms and the reason is named`() {
        val silent = SpecGraphAtomizer { _, _ -> throw DocumentNotRead("no model\nis set up") }
        val atomization = silent.atomizeToRecords(root, "the text", fingerprint)
        assertFalse(atomization.usable)
        assertEquals(SpecGraphAtomizer.NOT_READ + "no model is set up", atomization.evidenceLine)
        val nothing = SpecGraphAtomizer { _, _ -> readingOf() }.atomizeToRecords(root, "the text", fingerprint)
        assertFalse(nothing.usable)
        assertContains(nothing.evidenceLine, "asks for nothing")
    }

    @Test
    fun `the planner gets the atoms with their origin, or a refusal`() {
        val evidence = mutableListOf<String>()
        val atomizer = SpecGraphAtomizer { _, _ -> readingOf(readAtom(1, "It has a door.")) }
        val set = SpecGraphCanonicalAtomProvider(root, atomizer, evidence::add).atomsFor("p", "nl-prompt", "the text", fingerprint, "spans")
        val atom = set.atoms.single()
        assertEquals("It has a door.", atom.statement)
        assertEquals("p", atom.projectId)
        assertEquals("nl-prompt:L1-L1", atom.sourceCoordinates)
        assertEquals("nl-prompt:L1-L1", atom.sectionId)
        assertEquals("a".repeat(64), atom.sourceDocumentSha256)
        assertTrue(evidence.any { "source=nl-prompt PASS:" in it }, "$evidence")

        val silent = SpecGraphCanonicalAtomProvider(root, SpecGraphAtomizer { _, _ -> throw DocumentNotRead("nobody is there") }, evidence::add)
        assertContains(assertFailsWith<DocumentNotRead> { silent.atomsFor("p", "nl-prompt", "the text", fingerprint, "spans") }.message.orEmpty(), "nobody is there")
        assertContains(evidence.last(), "source=nl-prompt SKIPPED_SOFT_FAIL")
    }
}

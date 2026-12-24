package atropos.core.planning

import atropos.core.dag.DagStore
import atropos.core.specgraph.DocumentNotRead
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

@Charter(
    id = "CH-plan-from-reading-01",
    guards = ["SD12-AF-02"],
    statement = "If a plan is made from a text, then its steps are what a reader understood of that text, and an unread text gives no plan.",
    hit = "The steps carry the statements of the reading, and nothing is stored when nobody could read.",
    miss = "A plan is put together from words that were counted, and looks like one that was understood.",
    reviewBy = "2027-06-23"
)
class InternalPlanningGraphServiceTest {
    private val root: Path = Files.createTempDirectory("plan-from-reading")
    private val sources = mapOf("requirements" to "whatever stands here", "prompt" to "and here")

    private fun plan(provider: CanonicalAtomProvider) = InternalPlanningGraphService(repoRoot = root, canonicalAtoms = provider)
        .planFromTexts("project", "label", sources, "prompt-0123456789abcdef", "application@0-11|class=feature")

    private fun atom(id: String, statement: String, source: String) =
        InternalAtom(id = id, projectId = "project", documentId = source, sectionId = id, statement = statement, sourceCoordinates = "L1-L1")

    @Test
    fun the_steps_are_what_was_understood_and_a_demand_of_two_texts_is_one_step() {
        val dag = plan { _, source, _, _, _ ->
            CanonicalAtomSet(listOf(atom("a", "It has a door.", source), atom("only-$source", "Said in $source.", source)), "read")
        }
        val payloads = dag.nodes.mapNotNull { it.actionPayload }
        assertEquals(1, payloads.count { "It has a door." in it })
        sources.keys.forEach { name -> assertEquals(1, payloads.count { "Said in $name." in it }) }
        assertTrue(Files.isRegularFile(dag.metaFile))
    }

    @Test
    fun an_unread_text_gives_no_plan() {
        assertFailsWith<DocumentNotRead> { plan { _, _, _, _, _ -> throw DocumentNotRead("nobody is there") } }
        assertEquals(emptyList(), DagStore(root).listDags())
    }
}

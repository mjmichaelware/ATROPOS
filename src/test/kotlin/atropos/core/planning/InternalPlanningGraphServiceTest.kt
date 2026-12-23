package atropos.core.planning

import atropos.core.verification.charter.Charter
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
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
    @Test
    fun unusable_specgraph_continues_through_internal_extractor_and_persists_dag() {
        val root = Files.createTempDirectory("internal-dag-fallback")
        val service = InternalPlanningGraphService(
            repoRoot = root,
            canonicalAtoms = object : CanonicalAtomProvider {
                override fun atomsFor(
                    projectId: String,
                    sourcePath: String,
                    content: String,
                    promptFingerprint: String,
                    promptSpans: String
                ): CanonicalAtomSet? = null
            }
        )

        val dag = service.planFromTexts(
            projectId = "factory-fallback",
            label = "fallback",
            sources = mapOf("requirements" to "The application must persist state and verify tests."),
            promptFingerprint = "prompt-0123456789abcdef",
            promptSpans = "application@0-11|class=feature"
        )

        assertFalse(dag.nodes.isEmpty())
        assertTrue(Files.isRegularFile(dag.metaFile))
        assertTrue(dag.nodes.any { it.label.contains("data_lifecycle") })
    }
}

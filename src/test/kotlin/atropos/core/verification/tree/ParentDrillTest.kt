package atropos.core.verification.tree

import atropos.core.dag.DAGNodeState
import atropos.core.verification.charter.Charter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-parent-drill-01",
    guards = ["SD12-TT-06"],
    statement = "If a node has children, then it must list duties that assign every clause of its charter to a child and cover every child, and it may pass only when its assembled drill accepts the recorded inputs and rejects the same inputs with the injected fault.",
    hit = "A parent with missing, foreign or uncovered duties fails coverage; a drill that misses its fault, or whose concurrent assemblies disagree, keeps the parent red; the P3 drill accepts the recorded runs and catches the fake success.",
    miss = "A parent passes with a child that carries no duty, a drill that cannot tell a fake success from a real one counts as ready, or a parent is evaluated while a child is red.",
    reviewBy = "2027-06-19"
)
class ParentDrillTest {
    private fun leaf(id: String) = PurposeNode(id, TreeLevel.CAPABILITY, "purpose", "If x, then y.", listOf("src/main/kotlin/$id/**"), emptyList())

    private fun parent(duties: List<Duty>) =
        PurposeNode("P", TreeLevel.PILLAR, "pillar", "If a, then b and c.", emptyList(), listOf(leaf("A"), leaf("B")), duties)

    private class FakeDrill(private val catches: Boolean, private val cleanOk: Boolean = true) : ScenarioDrill {
        override val nodeId = "P"
        override fun inputs() = listOf(DrillInput("x", mapOf("v" to "1"), "recorded"))
        override fun injectFault() = FaultSpec(FaultKind.WRONG_VALUE, "v=2")
        override fun run(inputs: List<DrillInput>, fault: FaultSpec?): DrillResult = when {
            fault == null -> DrillResult(cleanOk, if (cleanOk) emptyList() else listOf("clean rejected"))
            catches -> DrillResult(false, listOf("caught"))
            else -> DrillResult(true, emptyList())
        }
    }

    @Test
    fun `duties must cover every child and only children`() {
        assertEquals(emptyList(), ParentDuties.gaps(parent(listOf(Duty("b", "A"), Duty("c", "B")))))
        val gaps = ParentDuties.gaps(parent(listOf(Duty("b", "A"), Duty("c", "Z"))))
        assertTrue(gaps.any { "B carries no duty" in it })
        assertTrue(gaps.any { "Z, which is not its child" in it })
        assertTrue(ParentDuties.gaps(parent(emptyList())).single().contains("lists no duties"))
    }

    @Test
    fun `drill that misses its fault or rejects clean inputs is not ready`() {
        assertTrue(DrillRunner.run(FakeDrill(catches = true)).ready)
        assertFalse(DrillRunner.run(FakeDrill(catches = false)).ready)
        assertFalse(DrillRunner.run(FakeDrill(catches = true, cleanOk = false)).ready)
    }

    @Test
    fun `parent is evaluated only after children are green and needs a ready drill`() {
        val tree = VerificationTree(parent(listOf(Duty("b", "A"), Duty("c", "B"))), emptyList(), "{}")
        val green = mapOf("A" to DAGNodeState.COMPLETED, "B" to DAGNodeState.COMPLETED)
        assertFalse(tree.evaluate("P", mapOf("A" to DAGNodeState.COMPLETED), DrillCatalog(listOf(FakeDrill(true)))).passed)
        assertTrue(tree.evaluate("P", green, DrillCatalog(listOf(FakeDrill(true)))).passed)
        assertFalse(tree.evaluate("P", green, DrillCatalog(listOf(FakeDrill(false)))).passed)
        assertFalse(tree.evaluate("P", green, DrillCatalog(emptyList())).passed)
    }

    @Test
    fun `verification pillar drill accepts the recorded runs and catches the fake success`() {
        val outcome = DrillRunner.run(VerificationPillarDrill(parallelism = 4))
        assertTrue(outcome.cleanAccepted, outcome.summary)
        assertTrue(outcome.faultDetected, outcome.summary)
    }

    @Test
    fun `every parent in the shipped tree covers its children with duties`() {
        val tree = VerificationTree.load(java.nio.file.Paths.get("").toAbsolutePath()) ?: error("tree missing")
        assertEquals(emptyList(), ParentDuties.treeGaps(tree))
    }
}

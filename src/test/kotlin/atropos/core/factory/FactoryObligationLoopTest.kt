package atropos.core.factory

import atropos.core.dag.DagNode
import atropos.core.dag.DagNodeAction
import atropos.core.dag.DagNodeState
import atropos.core.dag.DagStore
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@Charter(
    id = "CH-factory-loop-01",
    guards = ["SD12-AF-07"],
    statement = "If a factory run goes through its steps, then it goes on while something gets done and stops as soon as nothing does.",
    hit = "Steps run in the order they depend on each other, and a round that finishes nothing ends the run with its reason.",
    miss = "The same round is run again and again with nothing to show for it, and the step counts as done or the run as busy.",
    reviewBy = "2027-06-23"
)
class FactoryObligationLoopTest {
    @Test
    fun outer_loop_refuses_wave_that_executes_no_atoms() {
        val root = Files.createTempDirectory("factory-loop")
        val store = DagStore(root)
        val dag = store.createDag("calculator", listOf(node("requirements")), "run-1")
        val freeze = FactoryAcceptanceFreeze.create("a".repeat(64), "b".repeat(64), dag.nodes.map { it.id }, "CLI@1-1")

        var rounds = 0
        val result = FactoryObligationLoop(store, repoRoot = root).executeUntilSettled(dag.id, freeze) { rounds++; emptySet() }
        assertEquals("halted_unresolved_atom", result.terminationReason)
        assertEquals(1, rounds)
        assertTrue(store.readDag(dag.id)!!.nodes.none { it.state == DagNodeState.COMPLETE })
    }

    @Test
    fun outer_loop_executes_dependency_waves_until_open_work_is_empty() {
        val root = Files.createTempDirectory("factory-outer-loop")
        val store = DagStore(root)
        val dag = store.createDag("waves", listOf(node("a"), node("b", listOf("a")), node("c", listOf("b"))), "run")
        val freeze = FactoryAcceptanceFreeze.create("a".repeat(64), "b".repeat(64), dag.nodes.map { it.id }, "CLI@1-1")
        val seen = mutableListOf<List<String>>()
        val result = FactoryObligationLoop(store, repoRoot = root).executeUntilSettled(dag.id, freeze) { ready ->
            seen += ready.map { it.id }
            ready.map { it.id }.toSet()
        }
        assertEquals("open_work=0", result.terminationReason)
        assertEquals(3, result.wavesExecuted)
        assertEquals(listOf("a"), seen[0])
        assertTrue(result.snapshot.canComplete)
    }

    private fun node(id: String, dependencies: List<String> = emptyList()): DagNode = DagNode(
        id = id,
        label = id,
        dependencies = dependencies,
        action = DagNodeAction.VERIFY,
        createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH,
        metaFile = PathPlaceholder
    )

    companion object {
        private val PathPlaceholder = java.nio.file.Paths.get("placeholder")
    }
}

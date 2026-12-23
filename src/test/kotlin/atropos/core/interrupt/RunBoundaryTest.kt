/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.interrupt

import atropos.core.dag.DagNode
import atropos.core.dag.DagNodeAction
import atropos.core.dag.DagNodeState
import atropos.core.dag.DagStore
import atropos.core.factory.FactoryAcceptanceFreeze
import atropos.core.factory.FactoryObligationLoop
import atropos.core.policy.BoundedProcessRunner
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.time.Instant
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@Charter(
    id = "CH-run-boundary-01",
    guards = ["SD12-AF-02"],
    statement = "If the operator asks a run to stop, then that run stops at its next step and a program it is waiting for ends when the stop is a hard one.",
    hit = "A build loop starts no further step after the request, a sleeping program is ended at once, and a second request later works again.",
    miss = "The request is accepted and the work goes on, or an old request stops a run that began after it.",
    reviewBy = "2027-06-23"
)
class RunBoundaryTest {
    private val root = Files.createTempDirectory("run-boundary")

    @BeforeTest
    @AfterTest
    fun nobody_has_asked_yet() = InterruptRegistry.controller.clear()

    private fun step(id: String) = DagNode(
        id = id, label = "true", action = DagNodeAction.RUN_TEST,
        createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH, metaFile = root.resolve("placeholder")
    )

    /** Runs a chain of steps in the factory's loop, one per round. Returns the steps that ran and why it ended. */
    private fun run(vararg ids: String, during: (String) -> Unit): Pair<List<String>, String> {
        val store = DagStore(root)
        val dag = store.createDag("chain", ids.map(::step), "run")
        val ran = mutableListOf<String>()
        val freeze = FactoryAcceptanceFreeze.create("a".repeat(64), "b".repeat(64), ids.toList(), "CLI@1-1")
        val result = FactoryObligationLoop(store, repoRoot = root).executeUntilSettled(dag.id, freeze) { ready ->
            val next = ready.first()
            ran += next.id
            during(next.id)
            store.writeNode(next.copy(state = DagNodeState.COMPLETE))
            setOf(next.id)
        }
        return ran to result.terminationReason
    }

    @Test
    fun `a factory run starts no step after the request`() {
        val (ran, reason) = run("a", "b", "c") { if (it == "a") InterruptRegistry.request(InterruptLevel.SOFT, "operator") }
        assertEquals(listOf("a"), ran)
        assertTrue("operator" in reason, reason)
        assertEquals("b", InterruptRegistry.controller.state().taken?.resumePoint)
    }

    @Test
    fun `a request from before a run does not stop it and a later one does`() {
        InterruptRegistry.request(InterruptLevel.SOFT, "operator")
        Thread.sleep(5)
        assertEquals(listOf("a", "b"), run("a", "b") {}.first)

        val outer = RunBoundary("outer")
        val inner = RunBoundary("inner")
        InterruptRegistry.request(InterruptLevel.HARD, "operator")
        assertNotNull(inner.stop("step"))
        assertNotNull(outer.stop("next"), "the run around it ends as well")

        val later = RunBoundary("later", began = Instant.now().plusMillis(1))
        assertNull(later.stop("step"))
        Thread.sleep(5)
        InterruptRegistry.request(InterruptLevel.SOFT, "operator")
        assertNotNull(later.stop("step"), "a spent request must not swallow the next one")
    }

    @Test
    fun `a hard stop ends the program that is being waited for`() {
        val asks = thread { Thread.sleep(400); InterruptRegistry.request(InterruptLevel.HARD, "operator") }
        val began = System.nanoTime()
        val result = BoundedProcessRunner().run(listOf("sleep", "30"), root, 40_000, 4_096, 10)
        asks.join()
        assertNull(result.exitCode)
        assertTrue(System.nanoTime() - began < 15_000_000_000, "it waited for the program to end by itself")

        Thread.sleep(5)
        assertEquals(0, BoundedProcessRunner().run(listOf("sleep", "1"), root, 40_000, 4_096, 10).exitCode, "a program started afterwards is not touched")
    }
}

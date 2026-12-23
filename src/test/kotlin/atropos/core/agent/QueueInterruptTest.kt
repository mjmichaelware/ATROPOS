/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.agent

import atropos.core.AtroposConfig
import atropos.core.interrupt.InterruptRegistry
import atropos.core.queue.QueueInterruptCoordinator
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-queue-stop-01",
    guards = ["SD12-AF-02"],
    statement = "If the queue is frozen or an entry is stopped, then no work starts from the queue and the stopped entry stays stopped, also after a restart.",
    hit = "A frozen queue starts nothing until it is released, and an entry that was stopped at once is stored as failed with who stopped it.",
    miss = "A frozen queue still runs its next entry, or a stopped entry is written back as running or waiting.",
    reviewBy = "2027-06-23"
)
class QueueInterruptTest {
    private val root = Files.createTempDirectory("queue-stop")
    private val collector = AgentContextCollector(repoRoot = root)

    /** The queue as a program that was just started sees it: everything comes from the folder. */
    private fun started() = AgentQueueService(AtroposConfig.load(), collector)

    @AfterTest
    fun nobody_is_asked_to_stop() = InterruptRegistry.controller.clear()

    @Test
    fun `a frozen queue starts nothing until it is released`() {
        val entry = started().enqueue("write a note")
        started().interrupts.setQueueFreeze(true, "moving house", "owner")

        val next = started().runNext("nobody")
        assertFalse(next.ran)
        assertTrue("moving house" in next.message, next.message)
        assertFalse(started().resume("nobody", entry.id).ran)
        assertEquals(AgentQueueState.QUEUED, started().resolve(entry.id)?.state)

        started().interrupts.setQueueFreeze(false, null, "owner")
        assertFalse(QueueInterruptCoordinator.freezeOf(root).isFrozen)
        // Nothing is left to run, so that the answer is about the queue and nobody is asked for real.
        started().cancel(entry.id)
        assertFalse("frozen" in started().runNext("nobody").message)
    }

    @Test
    fun `an entry that was stopped stays stopped`() {
        val store = AgentQueueStore(root)
        val waiting = started().enqueue("wait")
        assertTrue(started().interrupts.executeHardInterrupt(waiting.id, "phone"))
        assertEquals(AgentQueueState.CANCELLED, started().resolve(waiting.id)?.state)

        val entry = started().enqueue("work")
        val running = store.markRunning(store.acquireLease(entry.id, store.ownerId(), 60).record!!)
        assertTrue(store.runsHere(running))
        assertTrue(started().interrupts.executeHardInterrupt(entry.id, "phone"))

        val stopped = started().resolve(entry.id)!!
        assertEquals(AgentQueueState.FAILED, stopped.state)
        assertTrue("phone" in stopped.failureReason.orEmpty())
        assertFalse(started().interrupts.executeHardInterrupt(entry.id, "phone"), "it had already ended")
        assertFalse(started().interrupts.executeHardInterrupt("queue-nobody", "phone"))
        assertFalse(started().runNext("nobody").ran)
        assertTrue(InterruptRegistry.controller.state().requested != null, "what the entry had started is ended too")
    }
}

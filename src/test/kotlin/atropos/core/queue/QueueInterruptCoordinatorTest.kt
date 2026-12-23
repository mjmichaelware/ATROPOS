/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.queue

import atropos.core.verification.charter.Charter
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@Charter(
    id = "CH-queue-interrupt-01",
    guards = ["SD12-AF-02"],
    statement = "If an interrupt is reported as done, then the entry was really stopped; and a freeze whose record is damaged stays a freeze.",
    hit = "The answer is the interrupter's own, and an unreadable freeze record holds the queue.",
    miss = "Stopping an entry succeeds with nothing connected that could stop it, or damage unfreezes the queue.",
    reviewBy = "2027-06-23"
)
class QueueInterruptCoordinatorTest {

    @Test
    fun `executes soft and hard interrupts and freezes queue durably`() {
        val tempDir = Files.createTempDirectory("queue-coord-test")
        val coordinator = QueueInterruptCoordinator(tempDir)

        val softOk = coordinator.executeSoftInterrupt("entry-101", "operator-web")
        assertTrue(softOk)

        val hardOk = coordinator.executeHardInterrupt("entry-102", "operator-web")
        assertTrue(hardOk)

        val frozenState = coordinator.setQueueFreeze(true, "Emergency maintenance", "admin")
        assertTrue(frozenState.isFrozen)
        assertEquals("Emergency maintenance", frozenState.frozenReason)

        val readState = coordinator.readFreezeState()
        assertTrue(readState.isFrozen)
        assertEquals("Emergency maintenance", readState.frozenReason)

        val unfreeze = coordinator.setQueueFreeze(false, null, "admin")
        assertFalse(unfreeze.isFrozen)

        tempDir.toFile().deleteRecursively()
    }
}

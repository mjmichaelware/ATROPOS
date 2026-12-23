/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.memory

import atropos.core.verification.charter.Charter
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@Charter(
    id = "CH-memory-sync-01",
    guards = ["SD12-HV-04"],
    statement = "If a memory sync is reported as done, then the recorded trajectories were handed over and accepted.",
    hit = "The records that were written are the records that are sent, and a refusal is a failure.",
    miss = "A sync succeeds although nothing was sent.",
    reviewBy = "2027-06-23"
)
class NeuralMemoryDopamineSyncTest {

    @Test
    fun `records trajectory and queries failure experiences`() {
        val tempDir = Files.createTempDirectory("dopamine-test")
        val sync = NeuralMemoryDopamineSync(tempDir)

        val record = EpisodicMemoryRecord(
            issueId = "astropy__astropy-11693",
            benchmarkName = "swe-bench-pro",
            durationMs = 12000L,
            patchSha256 = "dummy-sha256",
            finalReward = 0.0, // Failed run
            steps = listOf(
                TrajectoryStep(1, 1500, "Inspected wcs.py with ghp_testkey1234567890123456789012345678", 0, 0.0)
            )
        )

        val path = sync.recordTrajectory(record)
        assertTrue(Files.exists(path))

        val failures = sync.querySimilarFailureTrajectories("context length")
        assertEquals(1, failures.size)
        assertEquals("astropy__astropy-11693", failures[0].issueId)
        assertTrue(failures[0].steps[0].actionSummary.contains("[REDACTED_SECRET]"))

        tempDir.toFile().deleteRecursively()
    }
}

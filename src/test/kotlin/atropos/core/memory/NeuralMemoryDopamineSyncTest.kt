/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.memory

import atropos.core.verification.charter.Charter
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
                TrajectoryStep(1, 1500, "Inspected wcs.py with ghp_" + "a1B2".repeat(9), 0, 0.0)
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

    @Test
    fun `what was recorded is what is sent, and only an accepted transfer counts`() {
        val root = Files.createTempDirectory("dopamine-push")
        val sent = mutableListOf<Map<String, Any?>>()
        var accepts = true
        val sync = NeuralMemoryDopamineSync(root, ship = { _, _, records -> sent += records; accepts })
        fun record(issue: String) =
            sync.recordTrajectory(EpisodicMemoryRecord(issue, "own", 5L, "sha", 1.0, listOf(TrajectoryStep(1, 10, "read it", 0, 1.0))))

        assertFalse(sync.pushDopamineSync("owner/data", hfToken = "token"), "nothing was recorded yet")
        record("one")
        record("two")
        assertFalse(sync.pushDopamineSync("owner/data", hfToken = " "), "there is no token")
        assertTrue(sent.isEmpty())
        assertTrue(sync.pushDopamineSync("owner/data", hfToken = "token"))
        assertEquals(listOf<Any?>("one", "two"), sent.map { it["issueId"] })
        accepts = false
        assertFalse(sync.pushDopamineSync("owner/data", hfToken = "token"), "the dataset refused it")
    }
}

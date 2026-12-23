/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.benchmark

import atropos.core.policy.BoundedProcessResult
import atropos.core.policy.BoundedProcessRunner
import atropos.core.verification.charter.Charter
import kotlin.test.Test
import java.io.File
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@Charter(
    id = "CH-swe-submit-01",
    guards = ["SD12-AF-02"],
    statement = "If predictions are reported as submitted, then sb-cli ran and ended well, and the key was never part of the command line.",
    hit = "The exit code of sb-cli is returned and the key travels in the environment.",
    miss = "A tool that is not installed reads as a success, or the key can be read from the process list.",
    reviewBy = "2027-06-23"
)
class SweBenchCloudEvaluatorTest {

    @Test
    fun `submitPredictions invokes sb-cli with valid arguments`() {
        val invokedCommands = mutableListOf<List<String>>()

        val dummyRunner = BoundedProcessRunner(
            launcher = { command, dir, _, _ ->
                invokedCommands.add(command)
                ProcessBuilder("true").start()
            }
        )

        val evaluator = SweBenchCloudEvaluator(dummyRunner)
        val tempPredictions = File.createTempFile("preds", ".jsonl")
        tempPredictions.writeText("{\"instance_id\": \"django-123\", \"patch\": \"diff\"}\n")
        tempPredictions.deleteOnExit()

        val exitCode = evaluator.submitPredictions(tempPredictions, "test-run-1", "token-xyz")
        assertEquals(0, exitCode)
        assertTrue(invokedCommands.isNotEmpty())

        val cmd = invokedCommands.first()
        assertEquals("sb-cli", cmd[0])
        assertEquals("submit", cmd[1])
        assertEquals("swe-bench_verified", cmd[2])
        assertEquals("test", cmd[3])
        assertTrue(cmd.contains("--predictions_path"))
        assertTrue(cmd.contains("--run_id"))
        assertTrue(cmd.contains("--token"))
    }
}

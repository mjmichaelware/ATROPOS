/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.benchmark

import atropos.core.policy.BoundedProcessRunner
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals

@Charter(
    id = "CH-swe-submit-01",
    guards = ["SD12-AF-02"],
    statement = "If predictions are reported as submitted, then sb-cli ran and ended well, and the key was never part of the command line.",
    hit = "The exit code of sb-cli is returned and the key travels in the environment.",
    miss = "A tool that is not installed reads as a success, or the key can be read from the process list.",
    reviewBy = "2027-06-23"
)
class SweBenchCloudEvaluatorTest {
    private val predictions = Files.createTempFile("predictions", ".jsonl").toFile().apply { writeText("{}\n") }

    @Test
    fun the_exit_code_of_sb_cli_is_returned_and_the_key_stays_off_the_command_line() {
        var command = emptyList<String>()
        var environment = emptyMap<String, String>()
        val evaluator = SweBenchCloudEvaluator(
            BoundedProcessRunner { arguments, _, variables, _ ->
                command = arguments
                environment = variables
                ProcessBuilder("sh", "-c", "exit 3").start()
            }
        )

        assertEquals(3, evaluator.submitPredictions(predictions, "run-1", "the-key"))
        assertEquals(listOf("sb-cli", "submit", "swe-bench_verified", "test"), command.take(4))
        assertFalse(command.any { "the-key" in it }, "$command")
        assertEquals("the-key", environment["SWEBENCH_API_KEY"])
    }

    @Test
    fun a_tool_that_is_not_installed_is_not_a_success() {
        val evaluator = SweBenchCloudEvaluator(BoundedProcessRunner { _, _, _, _ -> throw java.io.IOException("sb-cli not found") })

        assertNotEquals(0, evaluator.submitPredictions(predictions, "run-1", "the-key"))
    }
}

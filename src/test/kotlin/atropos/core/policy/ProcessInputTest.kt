/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.policy

import atropos.core.verification.charter.Charter
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@Charter(
    id = "CH-process-input-01",
    guards = ["SD12-AF-08"],
    statement = "If a program is given input, then it can answer before it has read all of it, or read none of it, and the time limit still holds.",
    hit = "Programs that answer line by line, stop early or never read all end with their own result or at the time limit.",
    miss = "Handing over the input waits for a program that waits itself, and the engine stands still without a limit.",
    reviewBy = "2027-06-23"
)
class ProcessInputTest {
    private val folder = Files.createTempDirectory("process-input-")
    private val much = ("a line\n".repeat(200_000)).toByteArray()

    private fun run(script: String, limit: Long = 20_000L) = BoundedProcessRunner().run(
        command = listOf("sh", "-c", script), directory = folder, timeoutMillis = limit,
        maxOutputBytes = 4_000_000, maxOutputLines = 1_000, standardInput = much, narrate = false
    )

    @Test
    fun `a program may answer while it still reads`() {
        val result = run("cat")
        assertEquals(0, result.exitCode)
        assertEquals(much.size.toLong(), result.totalOutputBytes)
    }

    @Test
    fun `a program that reads nothing ends with its own result`() {
        val result = run("echo done; exit 3")
        assertEquals(3, result.exitCode)
        assertEquals("done", result.stdout.trim())
    }

    @Test
    fun `the time limit holds for a program that never reads`() {
        val result = run("exec sleep 30", limit = 500L)
        assertTrue(result.timedOut)
        assertTrue(result.durationMillis < 20_000L)
    }
}

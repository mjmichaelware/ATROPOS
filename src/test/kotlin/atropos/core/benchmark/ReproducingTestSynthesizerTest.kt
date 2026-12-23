/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.benchmark

import atropos.core.verification.charter.Charter
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-reproducer-01",
    guards = ["SD12-AF-02"],
    statement = "If an issue is called reproduced or fixed, then a script really failed on the code without the patch and passed with it.",
    hit = "A script that shows the bug is confirmed, and only a patch that removes the bug is called a fix.",
    miss = "A broken script counts as a reproduced bug, or a patch counts as a fix although nothing ran.",
    reviewBy = "2027-06-23"
)
class ReproducingTestSynthesizerTest {

    @Test
    fun `parses requirements and synthesizes reproducer script`() {
        val tempDir = Files.createTempDirectory("reproducer-test")
        val synth = ReproducingTestSynthesizer(
            repoRoot = tempDir,
            sandboxRunner = { cmd -> Pair(1, "AssertionError: Reproduced bug condition") }
        )

        val issueText = "Bug: ValueError: cannot convert float NaN to integer\nExpected: None"
        val reqs = synth.parseIssueRequirements(issueText)
        assertTrue(reqs.isNotEmpty())

        val script = synth.synthesizeMinimalReproducer("test-issue-1", issueText, listOf("file.py"))
        assertTrue(script.contains("test-issue-1"))

        val result = synth.executeBaselineValidation(script)
        assertEquals(ReproducerStatus.CONFIRMED_FAILURE, result.status)
        assertEquals(1, result.baselineExitCode)

        val patchOk = synth.verifyPatchEliminatesBug(script, "+ fix applied")
        assertTrue(patchOk)

        tempDir.toFile().deleteRecursively()
    }
}

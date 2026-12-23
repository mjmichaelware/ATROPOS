/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.benchmark

import atropos.core.verification.charter.Charter
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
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
    private val project = Files.createTempDirectory("atropos-issue-").also { root ->
        Files.writeString(root.resolve("sums.py"), "def add(a, b):\n    return a - b\n")
        listOf(
            listOf("init", "-q"),
            listOf("add", "."),
            listOf("-c", "user.name=ATROPOS Test", "-c", "user.email=atropos@example.invalid", "commit", "-q", "-m", "initial")
        ).forEach { arguments ->
            val git = ProcessBuilder(listOf("git") + arguments).directory(root.toFile()).redirectErrorStream(true).start()
            val output = git.inputStream.bufferedReader().readText()
            check(git.waitFor() == 0) { "git ${arguments.first()} failed: $output" }
        }
    }
    private val script = """
        import sys
        from sums import add
        if add(2, 2) != 4:
            sys.stderr.write("REPRODUCED_FAIL: add(2, 2) gives %s" % add(2, 2))
            sys.exit(1)
    """.trimIndent() + "\n"
    private val fix = patch("    return a + b")
    private val runner = ReproducerRunner { command, directory ->
        val process = ProcessBuilder(command).directory(directory.toFile()).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        process.waitFor() to output
    }

    private fun patch(line: String) =
        "--- a/sums.py\n+++ b/sums.py\n@@ -1,2 +1,2 @@\n def add(a, b):\n-    return a - b\n+$line\n"

    private val synthesizer = ReproducingTestSynthesizer(project, runner = runner)

    @Test
    fun a_script_that_shows_the_bug_confirms_it_and_leaves_the_project_alone() {
        val result = synthesizer.executeBaselineValidation(script)

        assertEquals(ReproducerStatus.CONFIRMED_FAILURE, result.status, result.failureOutput)
        assertEquals(1, result.baselineExitCode)
        assertFalse(Files.exists(project.resolve(ReproducingTestSynthesizer.SCRIPT)))
    }

    @Test
    fun a_broken_script_or_one_that_passes_confirms_nothing() {
        assertEquals(ReproducerStatus.SYNTAX_CRASH, synthesizer.executeBaselineValidation("import no_such_module\n").status)
        assertEquals(ReproducerStatus.FALSE_POSITIVE_PASSED, synthesizer.executeBaselineValidation("import sums\n").status)
    }

    @Test
    fun only_a_patch_that_removes_the_bug_is_a_fix() {
        val fixed = synthesizer.verifyPatchEliminatesBug(script, fix)
        val stillWrong = synthesizer.verifyPatchEliminatesBug(script, patch("    return a * b + 1"))
        val foreign = synthesizer.verifyPatchEliminatesBug(script, fix.replace("sums.py", "other.py"))

        assertTrue(fixed.fixed, fixed.detail)
        assertFalse(stillWrong.fixed)
        assertTrue(stillWrong.detail.contains("CONFIRMED_FAILURE"), stillWrong.detail)
        assertEquals("the patch does not apply", foreign.detail)
        assertEquals("the patch changes no file", synthesizer.verifyPatchEliminatesBug(script, "").detail)
    }

    @Test
    fun a_patch_may_not_change_the_script_that_judges_it() {
        val cheat = "--- a/reproduce_issue.py\n+++ b/reproduce_issue.py\n@@ -1 +1 @@\n-import sys\n+raise SystemExit(0)\n"

        assertEquals("the patch changes the script that judges it", synthesizer.verifyPatchEliminatesBug(script, cheat).detail)
    }

    @Test
    fun without_an_author_or_a_runner_nothing_is_claimed() {
        val empty = ReproducingTestSynthesizer(project)

        assertNull(empty.synthesizeMinimalReproducer("i", "add is wrong", listOf("sums.py")))
        assertEquals(ReproducerStatus.NOT_RUN, empty.executeBaselineValidation(script).status)
        assertFalse(empty.verifyPatchEliminatesBug(script, fix).fixed)
    }
}

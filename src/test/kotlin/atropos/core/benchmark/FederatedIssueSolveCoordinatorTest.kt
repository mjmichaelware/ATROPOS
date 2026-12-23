/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.benchmark

import atropos.core.provider.CrossProviderCritiqueEngine
import atropos.core.provider.PatchReviewer
import atropos.core.provider.ReviewAnswer
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-federated-solve-01",
    guards = ["SD12-AF-02"],
    statement = "If a patch passes the federated solve, then the issue was reproduced, the patch removed it, and a provider that did not write it approved.",
    hit = "A real fix goes through all four roles; each missing or failing role stops the solve and is named.",
    miss = "A patch comes out for a file that does not exist, without a reproduction, or judged by its own author.",
    reviewBy = "2027-06-23"
)
class FederatedIssueSolveCoordinatorTest {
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

    private val issue = "add(2, 2) in sums.py gives 0, see also missing.py"

    private fun solve(
        author: ReproducerAuthor? = ReproducerAuthor { _, _, _ -> script },
        patches: PatchAuthor? = PatchAuthor { _, _, _, _ -> fix },
        reviewer: PatchReviewer? = PatchReviewer { _, _ -> ReviewAnswer(true, "correct") },
        auditor: String = "reviewer",
        text: String = issue
    ): RoleFederationState = FederatedIssueSolveCoordinator(
        repoRoot = project,
        reproducers = ReproducingTestSynthesizer(project, author, runner),
        critiqueEngine = CrossProviderCritiqueEngine(reviewer),
        patchAuthor = patches,
        authorProviderId = "author",
        auditorProviderId = auditor
    ).solve("issue-1", text)

    @Test
    fun a_real_fix_passes_all_four_roles() {
        val state = solve()

        assertTrue(state.auditPassed, state.detail)
        assertTrue(state.reproducerVerified)
        assertEquals(listOf("sums.py"), state.contextFiles)
        assertEquals(fix, state.candidatePatchDiff)
    }

    @Test
    fun the_role_that_could_not_do_its_work_stops_the_solve() {
        val stops = mapOf(
            AgentRoleType.REPO_SCOUT to solve(text = "missing.py is wrong"),
            AgentRoleType.BUG_REPRODUCER to solve(author = null),
            AgentRoleType.PATCH_SYNTHESIZER to solve(patches = null),
            AgentRoleType.REGRESSION_AUDITOR to solve(reviewer = null)
        )

        for ((role, state) in stops) {
            assertEquals(role, state.currentRole, state.detail)
            assertFalse(state.auditPassed)
        }
    }

    @Test
    fun a_patch_that_fixes_nothing_or_is_judged_by_its_author_does_not_pass() {
        val useless = solve(patches = PatchAuthor { _, _, _, _ -> patch("    return a - b  # patched") })
        val ownJudge = solve(auditor = "author")

        assertEquals(AgentRoleType.PATCH_SYNTHESIZER, useless.currentRole, useless.detail)
        assertFalse(useless.auditPassed)
        assertFalse(ownJudge.auditPassed)
        assertTrue(ownJudge.detail.contains("may not judge it"), ownJudge.detail)
    }
}

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.datacenter.harvester

import atropos.core.benchmark.AgentRoleType
import atropos.core.benchmark.RoleFederationState
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@Charter(
    id = "CH-issue-triage-01",
    guards = ["SD12-HV-05"],
    statement = "If an attempt on an issue is reported, then a solver really worked in a checkout of that project, and the checkout is gone afterwards.",
    hit = "The solver's own outcome is passed on, and only a verified patch becomes a proposal.",
    miss = "Success, a patch or a duration is reported for an attempt that never happened, or checkouts pile up.",
    reviewBy = "2027-06-23"
)
class AutonomousIssueTriagePipelineTest {
    private val issue = IssueRecord("GitLab", "group/tool", "12", "Wrong total", "The sum is off by one.")
    private val handoff = NonDestructiveHandoffService()
    private var checkout: Path? = null

    @Test
    fun without_a_solver_nothing_is_fetched_or_claimed() {
        val result = AutonomousIssueTriagePipeline(solver = null, checkout = { _, _ -> error("fetched") }).triage(issue)

        assertFalse(result.attempted)
        assertFalse(result.success)
        assertEquals("", result.generatedPatchDiff)
        assertTrue(result.verificationLog.contains("no solver"), result.verificationLog)
        assertNull(handoff.generatePrBody(issue, result))
    }

    @Test
    fun the_solver_works_in_the_projects_own_code_and_its_answer_is_passed_on() {
        val solved = attempt(accepted = true)
        val rejected = attempt(accepted = false)

        assertTrue(solved.attempted && solved.success, solved.verificationLog)
        assertEquals("diff for total", solved.generatedPatchDiff)
        assertTrue(rejected.attempted)
        assertFalse(rejected.success)
        val proposal = handoff.generatePrBody(issue, solved).orEmpty()
        assertTrue(proposal.contains("diff for total") && proposal.contains(NonDestructiveHandoffService.DISCLOSURE), proposal)
        assertNull(handoff.generatePrBody(issue, rejected), "a patch the auditor refused is not proposed")
    }

    @Test
    fun a_failed_checkout_or_a_crash_is_no_attempt_and_leaves_nothing_behind() {
        val missing = AutonomousIssueTriagePipeline(IssueSolver { _, _ -> error("solved without code") }, { _, _ -> "gone" }).triage(issue)
        val crashed = pipeline { _, _ -> error("model stopped") }.triage(issue)

        assertFalse(missing.attempted)
        assertTrue(missing.verificationLog.contains("gone"), missing.verificationLog)
        assertFalse(crashed.attempted || crashed.success)
        assertTrue(crashed.verificationLog.contains("model stopped"), crashed.verificationLog)
        assertFalse(Files.exists(checkout ?: error("nothing was checked out")))
    }

    private fun attempt(accepted: Boolean): TriageResult = pipeline { solved, code ->
        val word = Files.readString(code.resolve("total.txt"))
        RoleFederationState(solved.issueId, AgentRoleType.REGRESSION_AUDITOR, emptyList(), true, "diff for $word", accepted, "judged")
    }.triage(issue).also { assertFalse(Files.exists(checkout ?: error("nothing was checked out"))) }

    private fun pipeline(solver: IssueSolver) = AutonomousIssueTriagePipeline(solver, { url, into ->
        assertEquals("https://gitlab.com/group/tool.git", url)
        Files.writeString(into.resolve("total.txt"), "total")
        checkout = into
        null
    })
}

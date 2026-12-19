package atropos.core.verification.signoff

import atropos.core.verification.ApprovalRateMonitor
import atropos.core.verification.IndependentVerificationGate
import atropos.core.verification.SignOff
import atropos.core.verification.charter.Charter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@Charter(
    id = "CH-independent-signoff-01",
    guards = ["SD12-TT-11"],
    statement = "If an approval is submitted, then it must be refused when the approver is the author, shares the author's role, watched the build, or names no risk without completing the no-risk checklist.",
    hit = "Self-approval, same-role approval, watched-build approval and risk-free rubber stamps are all refused; an independent approval naming a risk passes.",
    miss = "Any of those four dependent approvals is accepted, or an independent approval is refused."
)
class IndependentSignOffTest {
    private val independent = SignOff(
        subject = "SD12-TT-11", author = "builder-1", authorRole = "specialist",
        approver = "auditor-7", approverRole = "auditor", watchedBuild = false, approved = true,
        risksNamed = listOf("parser may miss multi-line annotations")
    )

    private fun violations(signOff: SignOff) =
        IndependentVerificationGate.signOffViolations(signOff, ApprovalRateMonitor())

    @Test
    fun `independent approval naming a risk passes`() {
        assertEquals(emptyList(), violations(independent))
    }

    @Test
    fun `self approval is refused`() {
        assertTrue(violations(independent.copy(approver = "builder-1")).any { "is the author" in it })
    }

    @Test
    fun `same role approval is refused`() {
        assertTrue(violations(independent.copy(approverRole = "Specialist")).any { "author's role" in it })
    }

    @Test
    fun `approver who watched the build is refused`() {
        assertTrue(violations(independent.copy(watchedBuild = true)).any { "watched" in it })
    }

    @Test
    fun `rubber stamp without risk or checklist is refused but checklist makes it valid`() {
        val stamp = independent.copy(risksNamed = emptyList())
        assertTrue(violations(stamp).any { "names no risk" in it })
        assertEquals(emptyList(), violations(stamp.copy(noRiskChecklistComplete = true)))
    }

    @Test
    fun `approver who approves everything is flagged after enough reviews`() {
        val monitor = ApprovalRateMonitor(minimumReviews = 20)
        repeat(19) { monitor.record(independent.copy(subject = "s$it")) }
        assertEquals(false, monitor.isRubberStamping("auditor-7"))
        monitor.record(independent.copy(subject = "s19"))
        assertTrue(monitor.isRubberStamping("auditor-7"))
        assertTrue(IndependentVerificationGate.signOffViolations(independent, monitor).any { "re-audited" in it })
    }

    @Test
    fun `spot reaudit selection is deterministic and samples roughly one in ten`() {
        val monitor = ApprovalRateMonitor()
        val picks = (0 until 2000).count { monitor.selectedForReaudit("subject-$it") }
        assertEquals(monitor.selectedForReaudit("x"), monitor.selectedForReaudit("x"))
        assertTrue(picks in 120..280, "picked $picks of 2000")
    }
}

package atropos.core.verification.oversight

import atropos.core.governance.records.GovernanceRecordSink
import atropos.core.verification.charter.Charter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-babysitters-01",
    guards = ["SD12-TT-09"],
    statement = "If a node changes, then at least two overseers from other branches that share resources with it must be drawn by a lottery seeded with the commit SHA, their verdicts must stay sealed until all are in, disagreement must draw a third, and a failure citing no charter must go to review rather than be dropped.",
    hit = "Same-branch, same-author, recently paired and non-sharing candidates are excluded; the same SHA always draws the same overseers and a different SHA can draw others; opening before all seats submit throws; a tampered verdict fails its seal; a split panel draws a third; an uncharted failure is kept as a finding.",
    miss = "An overseer from the same branch or with nothing shared is drawn, the draw can be computed without the SHA, a verdict is readable early, or an uncharted failure silently disappears.",
    reviewBy = "2027-06-19"
)
class BabysitterTest {
    private val nodes = listOf("P1.C1", "P1.C2", "P2.C1", "P3.C3", "P4.C5", "P5.C1")
    private val shares = mapOf(
        setOf("P4.C5", "P3.C3") to setOf("imports:atropos.core.security", "law:INV-020"),
        setOf("P4.C5", "P2.C1") to setOf("imports:atropos.core.provider"),
        setOf("P4.C5", "P5.C1") to setOf("imports:atropos.cli.ui"),
        setOf("P4.C5", "P1.C1") to emptySet()
    )
    private fun assignment(authors: Map<String, String> = emptyMap(), recent: List<Rotation> = emptyList()) =
        BabysitterAssignment({ a, b -> shares[setOf(a, b)].orEmpty() }, { it.substringBefore('.') }, { authors[it] }, recent)

    private val sha = "56e55bdefe37a1b2c3d4"

    @Test
    fun `harvester changes are overseen by the secret policy branch among others`() {
        val candidates = assignment().candidates("P4.C5", nodes).map { it.overseer }
        assertEquals(listOf("P3.C3", "P2.C1", "P5.C1"), candidates)
        assertFalse("P1.C1" in candidates, "a node that shares nothing cannot oversee")
    }

    @Test
    fun `same author and recent pairings are excluded`() {
        val authors = mapOf("P4.C5" to "gemini", "P2.C1" to "gemini")
        val recent = listOf(Rotation("aaaaaaa", setOf("P4.C5" to "P3.C3")))
        assertEquals(listOf("P5.C1"), assignment(authors, recent).candidates("P4.C5", nodes).map { it.overseer })
    }

    @Test
    fun `the draw is reproducible from the SHA and needs the SHA`() {
        val first = assignment().draw("P4.C5", nodes, sha).map { it.overseer }
        assertEquals(2, first.size)
        assertEquals(first, assignment().draw("P4.C5", nodes, sha).map { it.overseer })
        assertEquals(2, first.toSet().size)
        assertFailsWith<IllegalArgumentException> { assignment().draw("P4.C5", nodes, "") }
    }

    private fun sealed(who: String, passed: Boolean, charter: String? = "CH-$who") =
        SealedVerdict.seal(Verdict(who, "P4.C5", passed, charter, if (passed) "ok" else "leaks a token"), "salt-$who")

    @Test
    fun `verdicts stay sealed until all seats are in`() {
        val panel = VerdictPanel("P4.C5")
        panel.submit("P3.C3", sealed("P3.C3", true))
        assertFailsWith<IllegalStateException> { panel.decide(seats = 2) { null } }
        panel.submit("P2.C1", sealed("P2.C1", true))
        assertTrue(panel.decide(seats = 2) { null }.passed)
    }

    @Test
    fun `a tampered seal is refused`() {
        val v = sealed("P3.C3", false)
        assertFailsWith<IllegalStateException> { v.open("0".repeat(64)) }
    }

    @Test
    fun `disagreement draws a third who decides`() {
        val panel = VerdictPanel("P4.C5")
        panel.submit("P3.C3", sealed("P3.C3", false))
        panel.submit("P2.C1", sealed("P2.C1", true))
        val outcome = panel.decide(seats = 2) { "P5.C1" to sealed("P5.C1", false) }
        assertTrue(outcome.thirdDrawn)
        assertFalse(outcome.passed)
    }

    @Test
    fun `a failure citing no charter becomes a finding and blocks the pass`() {
        val panel = VerdictPanel("P4.C5")
        panel.submit("P3.C3", sealed("P3.C3", true))
        panel.submit("P2.C1", sealed("P2.C1", false, charter = null))
        val outcome = panel.decide(seats = 2) { null }
        assertEquals(1, outcome.uncharted.size)
        assertFalse(outcome.passed)
    }

    @Test
    fun `ledger tracks coverage and reputation and ships records`() {
        val shipped = mutableListOf<String>()
        val ledger = OversightLedger(object : GovernanceRecordSink {
            override fun emit(kind: String, fields: Map<String, Any?>) { shipped += kind }
            override fun flush() = true
        })
        ledger.recordRotation(Rotation(sha, setOf("P4.C5" to "P3.C3")))
        assertEquals(0.5, ledger.coverage(listOf(setOf("P4.C5", "P3.C3"), setOf("P4.C5", "P2.C1"))))
        ledger.recordOutcome(PanelOutcome("P4.C5", false, emptyList(), false, emptyList()), "gemini")
        assertEquals(-1, ledger.reputationOf("gemini"))
        assertEquals(listOf("BABYSITTER_ROTATION", "REPUTATION", "REPUTATION", "OVERSIGHT_OUTCOME"), shipped)
    }
}

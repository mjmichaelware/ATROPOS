package atropos.core.verification.triage

import atropos.core.verification.charter.ChartedTest
import atropos.core.verification.charter.Charter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@Charter(
    id = "CH-test-triage-01",
    guards = ["SD12-TT-03"],
    statement = "If a test is triaged, then an expensive test that never caught a defect must be retired unless it guards a law, a law-guarding test may be deleted only with a replacement, and a kept test must carry a usable charter.",
    hit = "Each input lands on the verdict its rule names, and every verdict is recorded with an ID.",
    miss = "A law-guarding test is retired or deleted without a replacement, or an uncharted test is kept.",
    reviewBy = "2027-06-19"
)
class TestTriageTest {
    private val charter = ChartedTest("T.kt", "T", "CH-t-01", listOf("SD12-TT-03"), "If a, then b.", "b", "not b", "")
    private val cheap = TestCost(lines = 40, flakinessSignals = 0, editsNeeded = 0)
    private val costly = TestCost(lines = 400, flakinessSignals = 2, editsNeeded = 0)

    private fun decide(charter: ChartedTest? = this.charter, cost: TestCost = cheap, caught: Int = 0,
                       law: Boolean = false, replacement: String? = null) =
        TestTriage.decide(TriageInput("T.kt", charter, cost, caught, law, replacement))

    @Test
    fun `cheap charted test is kept`() = assertEquals(TriageVerdict.KEEP, decide().verdict)

    @Test
    fun `uncharted test must be fixed, never kept`() = assertEquals(TriageVerdict.FIX, decide(charter = null).verdict)

    @Test
    fun `defective charter must be fixed`() =
        assertEquals(TriageVerdict.FIX, decide(charter = charter.copy(statement = "Checks b")).verdict)

    @Test
    fun `expensive test that never caught anything is retired`() =
        assertEquals(TriageVerdict.RETIRE, decide(cost = costly).verdict)

    @Test
    fun `expensive test with a catch history is not retired`() =
        assertEquals(TriageVerdict.KEEP, decide(cost = costly, caught = 2).verdict)

    @Test
    fun `law guarding test is never retired and is deleted only with a replacement`() {
        assertEquals(TriageVerdict.KEEP, decide(cost = costly, law = true).verdict)
        val replaced = decide(cost = costly, law = true, replacement = "NewLawTest.kt")
        assertEquals(TriageVerdict.DELETE, replaced.verdict)
        assertTrue(replaced.recordId.startsWith("triage-"))
    }

    @Test
    fun `flakiness signals are counted`() {
        val source = "Thread.sleep(10)\nval t = Instant.now()\nval r = Random()\nval u = \"https://x\""
        assertEquals(4, TestTriage.flakinessSignals(source))
    }
}

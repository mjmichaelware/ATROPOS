package atropos.core.governance.records

import atropos.core.verification.charter.Charter
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

@Charter(
    id = "CH-governance-sink-01",
    guards = ["SD12-HV-07", "SD12-TT-11"],
    statement = "If shipping a batch of governance records fails, then every record must stay buffered for the next flush; if it succeeds, the buffer must empty.",
    hit = "A failed ship keeps all records; a successful ship clears exactly the shipped records.",
    miss = "Records are dropped on a failed ship, or kept after a successful one."
)
class GovernanceRecordSinkTest {
    private val fixed = Instant.parse("2026-12-19T00:00:00Z")

    @Test
    fun `failed ship keeps every record for the next flush`() {
        val sink = HuggingFaceGovernanceSink(ship = { false }, clock = { fixed })
        sink.emit("SIGN_OFF", mapOf("subject" to "a"))
        sink.emit("SIGN_OFF", mapOf("subject" to "b"))
        assertEquals(false, sink.flush())
        assertEquals(listOf("a", "b"), sink.pending().map { it["subject"] })
    }

    @Test
    fun `successful ship clears exactly what was shipped and stamps kind and time`() {
        val shipped = mutableListOf<Map<String, Any?>>()
        val sink = HuggingFaceGovernanceSink(ship = { shipped += it; true }, clock = { fixed })
        sink.emit("TEST_TRIAGE_VERDICT", mapOf("test" to "x"))
        assertTrue(sink.flush())
        assertTrue(sink.pending().isEmpty())
        assertEquals("TEST_TRIAGE_VERDICT", shipped.single()["kind"])
        assertEquals(fixed.toString(), shipped.single()["recorded_at"])
    }

    @Test
    fun `a ship that throws is treated as a failure, not a loss`() {
        val sink = HuggingFaceGovernanceSink(ship = { throw IllegalStateException("network down") })
        sink.emit("SIGN_OFF", emptyMap())
        assertEquals(false, sink.flush())
        assertEquals(1, sink.pending().size)
    }

    @Test
    fun `an unnamed record kind is refused`() {
        assertFailsWith<IllegalArgumentException> { HuggingFaceGovernanceSink(ship = { true }).emit(" ", emptyMap()) }
    }
}

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.provider

import atropos.core.verification.charter.Charter
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@Charter(
    id = "CH-provider-wait-01",
    guards = ["SD12-TT-07"],
    statement = "If a provider fails, then it is left out for exactly as long as that kind of failure calls for, and comes back by itself when waiting can help.",
    hit = "After a timeout or a rate limit the provider is used again within a minute or so; a declined card or a bad key keeps it out.",
    miss = "One timeout shuts a provider out for good, or a declined card is tried again and again.",
    reviewBy = "2027-06-23"
)
class QuotaLedgerWaitTest {
    private val start = 1_000_000L
    private val minute = 60_000L
    private val ready = ProviderQuotaRecord(
        "groq", CostMode.FREE, quotaWeight = 1, configured = true, verified = true, state = ProviderAvailabilityState.READY
    )

    private fun after(type: NormalizedProviderFailureType, retryAfterMs: Long? = null): ProviderQuotaRecord {
        val ledger = InMemoryQuotaLedger(listOf(ready))
        ledger.recordFailure("groq", ProviderFailure("groq", type, "groq failed", retryAfterMs = retryAfterMs), start)
        return ledger.get("groq")!!
    }

    @Test
    fun a_timeout_or_a_rate_limit_without_a_stated_wait_ends_by_itself() {
        for (type in listOf(NormalizedProviderFailureType.TIMEOUT, NormalizedProviderFailureType.UNAVAILABLE, NormalizedProviderFailureType.RATE_LIMITED)) {
            assertFalse(after(type).availableAt(start + 1_000), "$type")
            assertTrue(after(type).availableAt(start + 2 * minute), "$type")
        }
    }

    @Test
    fun a_stated_wait_is_kept() {
        val waiting = after(NormalizedProviderFailureType.RATE_LIMITED, retryAfterMs = 10 * minute)

        assertFalse(waiting.availableAt(start + 9 * minute))
        assertTrue(waiting.availableAt(start + 10 * minute))
    }

    @Test
    fun waiting_never_brings_back_a_declined_card_or_a_bad_key() {
        val aYear = start + 365L * 24 * 60 * minute

        assertFalse(after(NormalizedProviderFailureType.BILLING_REQUIRED).availableAt(aYear))
        assertTrue(after(NormalizedProviderFailureType.BILLING_REQUIRED).paidLocked)
        assertFalse(after(NormalizedProviderFailureType.AUTH_FAILED).availableAt(aYear))
    }

    @Test
    fun a_success_ends_the_wait() {
        val ledger = InMemoryQuotaLedger(listOf(ready))
        ledger.recordFailure("groq", ProviderFailure("groq", NormalizedProviderFailureType.TIMEOUT, "slow"), start)
        ledger.recordSuccess("groq", ProviderUsage(inputTokens = 1, outputTokens = 1), start + 1)

        val record = ledger.get("groq")!!
        assertEquals(ProviderAvailabilityState.READY, record.state)
        assertNull(record.cooldownUntilEpochMs)
    }

    @Test
    fun an_endless_wait_from_an_older_file_is_tried_again_after_a_restart() {
        val file = Files.createTempDirectory("atropos-quota-wait-").resolve("quota.tsv").toFile()
        FileQuotaLedger(file, listOf(ready.copy(state = ProviderAvailabilityState.COOLDOWN), ready.copy(providerId = "slow")))
            .recordFailure("slow", ProviderFailure("slow", NormalizedProviderFailureType.TIMEOUT, "slow"), start)

        val reopened = FileQuotaLedger(file)

        assertTrue(reopened.get("groq")!!.availableAt(start))
        assertFalse(reopened.get("slow")!!.availableAt(start))
        assertTrue(reopened.get("slow")!!.availableAt(start + minute))
    }
}

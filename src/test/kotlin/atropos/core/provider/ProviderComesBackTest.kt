/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.provider

import atropos.core.verification.charter.Charter
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-provider-back-01",
    guards = ["SD12-AF-02"],
    statement = "If a provider failed, then it is left alone for a while and asked again later without a restart.",
    hit = "A provider that failed is passed over at once and is free again when its pause is over, with its failures forgotten.",
    miss = "A provider that failed is hammered without a pause, or a run of several weeks loses every provider it has, one after the other.",
    reviewBy = "2027-06-23"
)
class ProviderComesBackTest {

    private val hour = 3_600_000L
    private fun paused(afterMillis: Long) = ProviderCircuitBreaker.isQuarantined("groq", System.currentTimeMillis() + afterMillis)

    @BeforeTest
    @AfterTest
    fun everybodyIsWell() = ProviderCircuitBreaker.reset()

    @Test
    fun `three failures are a pause and not the end`() {
        repeat(3) { ProviderCircuitBreaker.recordFailure("groq", "no connection") }
        assertTrue(paused(0))
        assertTrue(paused(60_000))
        assertFalse(paused(hour))
        ProviderCircuitBreaker.recordFailure("groq", "no connection")
        assertFalse(paused(0))
    }

    @Test
    fun `a refused key or an empty account is looked at again on the same day`() {
        ProviderCircuitBreaker.quarantine("groq", "HTTP 402")
        assertTrue(paused(hour))
        assertFalse(paused(24 * hour))
    }
}

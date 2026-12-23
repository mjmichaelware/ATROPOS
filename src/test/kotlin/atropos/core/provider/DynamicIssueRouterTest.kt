/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.provider

import atropos.core.verification.charter.Charter
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@Charter(
    id = "CH-issue-router-01",
    guards = ["SD12-AF-02"],
    statement = "If a provider is picked for an issue, then its recorded quota did not rule it out while another one was usable.",
    hit = "A provider that used up its quota is passed over for one that did not.",
    miss = "Every provider counts as available whatever the ledger says.",
    reviewBy = "2027-06-23"
)
class DynamicIssueRouterTest {

    @Test
    fun `resolves brackets based on token count`() {
        val router = DynamicIssueRouter()
        assertEquals(ContextBracket.RANGE_8K, router.resolveBracket(5_000))
        assertEquals(ContextBracket.RANGE_8K, router.resolveBracket(8_000))
        assertEquals(ContextBracket.RANGE_32K, router.resolveBracket(8_001))
        assertEquals(ContextBracket.RANGE_32K, router.resolveBracket(32_000))
        assertEquals(ContextBracket.RANGE_128K, router.resolveBracket(32_001))
        assertEquals(ContextBracket.RANGE_128K, router.resolveBracket(128_000))
        assertEquals(ContextBracket.RANGE_OVER_128K, router.resolveBracket(128_001))
        assertEquals(ContextBracket.RANGE_OVER_128K, router.resolveBracket(500_000))
    }

    @Test
    fun `selects appropriate provider and evicts sticky state`() {
        val router = DynamicIssueRouter(DefaultQuotaClient(InMemoryQuotaLedger(emptyList())))
        val providers = listOf(
            ProviderDescriptor("groq", "Groq Llama 3.3", CostMode.FREE, 1, emptySet(), contextWindowTokens = 8_192),
            ProviderDescriptor("deepseek_direct", "DeepSeek V3", CostMode.FREE, 1, emptySet(), contextWindowTokens = 64_000),
            ProviderDescriptor("gemini", "Gemini 2.0 Flash", CostMode.FREE, 1, emptySet(), contextWindowTokens = 1_000_000)
        )

        val targetSmall = router.selectNextProvider("issue-1", 4_000, providers)
        assertEquals("groq", targetSmall.selectedProviderId)
        assertEquals(ContextBracket.RANGE_8K, targetSmall.bracket)

        val targetMedium = router.selectNextProvider("issue-2", 20_000, providers)
        assertEquals("deepseek_direct", targetMedium.selectedProviderId)
        assertEquals(ContextBracket.RANGE_32K, targetMedium.bracket)

        val targetHuge = router.selectNextProvider("issue-3", 250_000, providers)
        assertEquals("gemini", targetHuge.selectedProviderId)
        assertEquals(ContextBracket.RANGE_OVER_128K, targetHuge.bracket)

        router.evictStickyState()
    }

    @Test
    fun `a provider that used up its quota is passed over until it resets`() {
        val providers = listOf(
            ProviderDescriptor("groq", "Groq", CostMode.FREE, 1, emptySet(), contextWindowTokens = 8_192),
            ProviderDescriptor("cerebras", "Cerebras", CostMode.FREE, 1, emptySet(), contextWindowTokens = 8_192)
        )
        fun choice(resetInMs: Long): String {
            val used = ProviderQuotaRecord(
                "groq", CostMode.FREE, 1,
                state = ProviderAvailabilityState.EXHAUSTED_UNTIL_RESET,
                resetAtEpochMs = System.currentTimeMillis() + resetInMs
            )
            return DynamicIssueRouter(DefaultQuotaClient(InMemoryQuotaLedger(listOf(used))))
                .selectNextProvider("issue-$resetInMs", 4_000, providers).selectedProviderId
        }

        assertEquals("cerebras", choice(resetInMs = 3_600_000))
        assertEquals("groq", choice(resetInMs = -1_000))
    }
}

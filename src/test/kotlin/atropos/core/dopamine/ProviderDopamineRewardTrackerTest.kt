/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.dopamine

import atropos.core.AIProvider
import atropos.core.ProviderFactory
import atropos.core.autonomy.RewardPenaltyStore
import atropos.core.provider.ProviderCascadeRouter
import atropos.core.provider.ProviderFailureMemoryStore
import atropos.core.verification.charter.Charter
import java.io.File
import java.nio.file.Files
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@Charter(
    id = "CH-provider-reward-01",
    guards = ["SD12-HV-01"],
    statement = "If a provider is rewarded, then something it did passed a check that is named; an answer alone earns nothing.",
    hit = "Rewards and penalties add up to the score that ranks the providers, and a chat answer leaves that score as it was.",
    miss = "Whoever talks most is ranked best, on the strength of a check that never took place.",
    reviewBy = "2027-06-23"
)
class ProviderDopamineRewardTrackerTest {

    private lateinit var tracker: ProviderDopamineRewardTracker
    private lateinit var tempDir: File

    @BeforeTest
    fun setup() {
        tempDir = Files.createTempDirectory("dopamine-test").toFile()
        val rewardStore = RewardPenaltyStore(
            storageDir = tempDir,
            storageFile = File(tempDir, "rewards.tsv")
        )
        val memoryStore = ProviderFailureMemoryStore()
        tracker = ProviderDopamineRewardTracker(
            rewardStore = rewardStore,
            memoryStore = memoryStore
        )
    }

    @Test
    fun `recordFailure assigns negative reward penalty minus 1`() {
        tracker.recordFailure(
            provider = "groq",
            action = "provider.code_generation",
            errorType = "SYNTAX_ERROR",
            exactMistake = "unclosed brace in function body"
        )

        val netScore = tracker.getNetRewardScore("groq")
        assertEquals(-1.0, netScore)
        assertEquals(1, tracker.getRecentPenaltyCount("groq"))
    }

    @Test
    fun `recordSuccess assigns positive reward plus 1`() {
        tracker.recordSuccess(
            provider = "groq",
            action = "provider.code_generation",
            details = "clean AST verified"
        )

        val netScore = tracker.getNetRewardScore("groq")
        assertEquals(1.0, netScore)
        assertEquals(0, tracker.getRecentPenaltyCount("groq"))
    }

    @Test
    fun `net dopamine score reflects cumulative penalties and rewards`() {
        tracker.recordFailure("gemini", "code_gen", "SYNTAX_ERROR", "broken syntax")
        tracker.recordFailure("gemini", "code_gen", "HOLLOW_STUB", "TODO() found")
        tracker.recordSuccess("gemini", "code_gen", details = "its tests passed")

        val netScore = tracker.getNetRewardScore("gemini")
        // -1.0 + -1.0 + 1.0 = -1.0
        assertEquals(-1.0, netScore)
    }

    @Test
    fun `an answer nobody checked earns nothing`() {
        val unchecked = "provider-nobody-checked"
        val before = ProviderDopamineRewardTracker.SHARED.getNetRewardScore(unchecked)
        val router = ProviderCascadeRouter(
            factory = ProviderFactory(),
            providerResolver = { provider ->
                object : AIProvider {
                    override val name: String = provider
                    override fun complete(prompt: String, context: String): String = "an answer"
                }
            }
        )
        val answer = router.completeWithCascade(requestedProvider = unchecked, prompt = "everything", context = "", providerOrderOverride = listOf(unchecked))
        assertEquals("an answer", answer.response)
        assertEquals(before, ProviderDopamineRewardTracker.SHARED.getNetRewardScore(unchecked))
    }
}

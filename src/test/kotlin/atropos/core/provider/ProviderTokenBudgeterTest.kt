/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.provider

import atropos.core.verification.charter.Charter
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@Charter(
    id = "CH-answer-room-01",
    guards = ["SD12-AF-02"],
    statement = "If a provider says how many tokens are left, then answers are kept below that, for as long as it is true and only when the provider said it.",
    hit = "A stated balance or limit lowers the room, and a limit that renews every minute is forgotten after a minute.",
    miss = "A number inside a model's own answer lowers the room, or an old limit keeps cutting answers short.",
    reviewBy = "2027-06-23"
)
class ProviderTokenBudgeterTest {

    @BeforeTest
    @AfterTest
    fun setUp() {
        ProviderTokenBudgeter.reset()
    }

    @Test
    fun calculates_minimal_repair_token_budget_based_on_lines() {
        // min(lines * 4 + 512, 2048)
        val budget10Lines = ProviderTokenBudgeter.calculateRepairBudget(10)
        assertEquals(552, budget10Lines)

        val budget100Lines = ProviderTokenBudgeter.calculateRepairBudget(100)
        assertEquals(912, budget100Lines)

        val budget1000Lines = ProviderTokenBudgeter.calculateRepairBudget(1000)
        assertEquals(2048, budget1000Lines) // clamped to ceiling
    }

    @Test
    fun clamps_budget_below_known_credit_balance() {
        // OpenRouter reports balance affording 947 tokens
        val errorBody = "HTTP 402 Payment Required: account balance only affording 947 tokens"
        ProviderTokenBudgeter.recordFeedback("openrouter", 402, emptyMap(), errorBody)

        val cap = ProviderTokenBudgeter.getCap("openrouter")
        assertEquals(947, cap)

        // Subsequent budget requests are clamped below the balance threshold
        val budget = ProviderTokenBudgeter.budgetFor("openrouter", requestedTokens = 4096)
        assertTrue(budget <= 947 - 50)
        assertEquals(897, budget)
    }

    @Test
    fun parses_rate_limit_token_headers() {
        val headers = mapOf(
            "x-ratelimit-remaining-tokens" to listOf("1500")
        )
        ProviderTokenBudgeter.recordFeedback("groq", 200, headers, "{}")

        val cap = ProviderTokenBudgeter.getCap("groq")
        assertEquals(1500, cap)

        val budget = ProviderTokenBudgeter.budgetFor("groq", requestedTokens = 4096)
        assertEquals(1450, budget)
    }

    @Test
    fun a_limit_per_minute_is_forgotten_after_a_minute() {
        var now = 1_000L
        ProviderTokenBudgeter.clock = { now }
        ProviderTokenBudgeter.recordFeedback("groq", 200, mapOf("x-ratelimit-limit-tokens" to listOf("6000"), "x-ratelimit-remaining-tokens" to listOf("400")), "{}")
        assertEquals(350, ProviderTokenBudgeter.budgetFor("groq"))
        now += 60_000
        assertNull(ProviderTokenBudgeter.getCap("groq"))
    }

    @Test
    fun numbers_in_a_successful_answer_are_not_an_account_balance() {
        ProviderTokenBudgeter.recordFeedback("groq", 200, emptyMap(), "class Account { var balance = 100 }")
        assertNull(ProviderTokenBudgeter.getCap("groq"))
    }

    @Test
    fun more_room_is_given_until_there_is_none() {
        val rooms = generateSequence(ProviderTokenBudgeter.budgetFor("groq")) { ProviderTokenBudgeter.moreThan(it, "groq") }.toList()
        assertEquals(rooms.sorted().distinct(), rooms)
        assertTrue(rooms.size > 1 && rooms.last() >= 16_384, "$rooms")
        ProviderTokenBudgeter.recordCap("groq", 500)
        assertNull(ProviderTokenBudgeter.moreThan(ProviderTokenBudgeter.budgetFor("groq"), "groq"))
    }
}

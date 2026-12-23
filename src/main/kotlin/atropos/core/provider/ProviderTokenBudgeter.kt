/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.provider

import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.regex.Pattern

/**
 * Dynamic token budgeter and quota capping engine.
 * Prevents credit exhaustion failures (such as HTTP 402) by calculating minimal
 * patch token budgets and dynamically clamping max_tokens based on provider limits.
 */
object ProviderTokenBudgeter {
    private const val DEFAULT_STANDARD_BUDGET = 2048
    private const val MAX_REPAIR_BUDGET = 2048
    private const val MIN_TOKEN_FLOOR = 256
    private const val BALANCE_SAFETY_MARGIN = 50
    private const val MAX_ANSWER = 32_768
    /** A small model that lost its way repeats itself, and on this device every token takes time. */
    private const val MAX_LOCAL_ANSWER = 8_192
    private const val MINUTE_MILLIS = 60_000L

    private class Cap(val tokens: Int, val until: Long)

    private val providerTokenCaps = ConcurrentHashMap<String, Cap>()
    internal var clock: () -> Long = System::currentTimeMillis
    private val balancePatterns = listOf(
        Pattern.compile("balance\\s+only\\s+affording\\s+(\\d+)\\s+tokens", Pattern.CASE_INSENSITIVE),
        Pattern.compile("afford(?:ing)?\\s+(\\d+)\\s+tokens", Pattern.CASE_INSENSITIVE),
        Pattern.compile("balance\\s*[:=]\\s*(\\d+)", Pattern.CASE_INSENSITIVE),
        Pattern.compile("remaining\\s*[:=]\\s*(\\d+)\\s+tokens", Pattern.CASE_INSENSITIVE),
        Pattern.compile("credit\\s+balance\\s+(?:of\\s+)?(\\d+)", Pattern.CASE_INSENSITIVE),
        Pattern.compile("(\\d+)\\s+tokens?\\s+remaining", Pattern.CASE_INSENSITIVE)
    )

    fun calculateRepairBudget(targetFileLines: Int): Int {
        val safeLines = targetFileLines.coerceAtLeast(1)
        val calculated = safeLines * 4 + 512
        return minOf(calculated, MAX_REPAIR_BUDGET)
    }

    fun budgetFor(
        providerId: String,
        requestedTokens: Int? = null,
        targetFileLines: Int? = null
    ): Int {
        val clean = providerId.trim().lowercase(Locale.US)
        val baseBudget = when {
            requestedTokens != null && requestedTokens > 0 -> requestedTokens
            targetFileLines != null && targetFileLines > 0 -> calculateRepairBudget(targetFileLines)
            else -> DEFAULT_STANDARD_BUDGET
        }

        val knownCap = getCap(clean)
        return if (knownCap != null && knownCap > 0) {
            val clamped = (knownCap - BALANCE_SAFETY_MARGIN).coerceAtLeast(MIN_TOKEN_FLOOR)
            minOf(baseBudget, clamped)
        } else {
            baseBudget
        }
    }

    /** More room for an answer that did not fit in [room] tokens, or null when it already had all there is. */
    fun moreThan(room: Int, providerId: String): Int? {
        val most = if (providerId.trim().equals("ollama", ignoreCase = true)) MAX_LOCAL_ANSWER else MAX_ANSWER
        return budgetFor(providerId, minOf(room * 4, most)).takeIf { it > room }
    }

    fun recordFeedback(
        providerId: String,
        statusCode: Int,
        headers: Map<String, List<String>>,
        body: String
    ) {
        val clean = providerId.trim().lowercase(Locale.US)
        val headerTokens = parseHeaderTokens(headers)
        if (headerTokens != null && headerTokens > 0) {
            // These limits are counted per minute, so what is left now says nothing about later.
            recordCap(clean, headerTokens, MINUTE_MILLIS)
            return
        }

        // A successful reply holds the model's own words, where a number says nothing about the account.
        if (statusCode in 200..299) return
        if (statusCode == 402 || body.contains("balance", ignoreCase = true) || body.contains("affording", ignoreCase = true)) {
            val parsed = parseBodyBalance(body)
            if (parsed != null && parsed > 0) {
                recordCap(clean, parsed)
            } else if (statusCode == 402) {
                recordCap(clean, MIN_TOKEN_FLOOR)
            }
        }
    }

    private fun parseHeaderTokens(headers: Map<String, List<String>>): Int? {
        val targetHeaders = listOf(
            "x-ratelimit-remaining-tokens",
            "x-ratelimit-limit-tokens",
            "cf-aig-token-count-remaining",
            "x-openrouter-tokens-remaining"
        )
        return targetHeaders.firstNotNullOfOrNull { name ->
            headers.entries.firstOrNull { it.key.trim().equals(name, ignoreCase = true) }
                ?.value?.firstOrNull()?.trim()?.toIntOrNull()
        }
    }

    private fun parseBodyBalance(body: String): Int? {
        if (body.isBlank()) return null
        for (pattern in balancePatterns) {
            val matcher = pattern.matcher(body)
            if (matcher.find()) {
                val numStr = matcher.group(1)
                numStr?.toIntOrNull()?.let { return it }
            }
        }
        return null
    }

    fun recordCap(providerId: String, cap: Int, forMillis: Long? = null) {
        val clean = providerId.trim().lowercase(Locale.US)
        if (cap > 0) {
            providerTokenCaps[clean] = Cap(cap, forMillis?.let { clock() + it } ?: Long.MAX_VALUE)
        }
    }

    fun getCap(providerId: String): Int? =
        providerTokenCaps[providerId.trim().lowercase(Locale.US)]?.takeIf { clock() < it.until }?.tokens

    fun reset() {
        providerTokenCaps.clear()
        clock = System::currentTimeMillis
    }
}

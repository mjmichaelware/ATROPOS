/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.provider

/**
 * Single authoritative lookup for a provider's usable context window.
 *
 * The descriptor registry owns provider metadata; this object translates it
 * into a context-window budget the cascade can rank and fit-check against.
 */
object ProviderContextWindow {
    const val DEFAULT_CONTEXT_WINDOW_TOKENS = 8_192
    private const val CHARS_PER_TOKEN = 4
    /** Code has more tokens than prose, and a guess that is too low makes the local server refuse. */
    private const val LOCAL_CHARS_PER_TOKEN = 3

    fun of(providerId: String, registry: ProviderDescriptorRegistry = StaticProviderDescriptorRegistry()): Int {
        val clean = providerId.trim().lowercase()
        return registry.getById(clean)?.contextWindowTokens?.takeIf { it > 0 }
            ?: DEFAULT_CONTEXT_WINDOW_TOKENS
    }

    fun estimateTokens(text: String): Int {
        if (text.isBlank()) return 0
        return (text.length + CHARS_PER_TOKEN - 1) / CHARS_PER_TOKEN
    }

    /** The window to ask a local server for. It has to hold the question and the answer; doubling keeps reloads rare. */
    fun localWindow(prompt: String, answerTokens: Int, most: Int = localLimit()): Int {
        val needed = prompt.length / LOCAL_CHARS_PER_TOKEN + answerTokens
        var window = DEFAULT_CONTEXT_WINDOW_TOKENS
        while (window < needed && window < most) window *= 2
        return minOf(window, most)
    }

    /** A larger window takes more memory, so the owner of a small device can set the limit. */
    private fun localLimit(): Int = System.getenv("OLLAMA_NUM_CTX")?.trim()?.toIntOrNull()?.takeIf { it > 0 } ?: of("ollama")

    fun fits(providerId: String, estimatedTokens: Int, registry: ProviderDescriptorRegistry = StaticProviderDescriptorRegistry()): Boolean {
        return of(providerId, registry) >= estimatedTokens
    }
}

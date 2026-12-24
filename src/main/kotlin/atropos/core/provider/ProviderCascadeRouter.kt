/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.provider

import atropos.core.AtroposConfig
import atropos.core.OllamaHealthProbe
import atropos.core.paid.EmergencyPaidGate
import atropos.core.provider.ProviderApprovalCard
import atropos.core.provider.ProviderPolicyGate
import atropos.core.security.TokenIsolationVault
import atropos.core.ProviderError
import atropos.core.ProviderFactory
import atropos.core.AIProvider
import atropos.core.FailureType
import atropos.core.ProviderErrorReader

data class ProviderCascadeResult(
    val providerName: String,
    val response: String,
    val errors: List<ProviderError>,
    val contextEnvelope: ContextEnvelope? = null,
    val queued: Boolean = false,
    val earliestRetryEpochMs: Long? = null,
    val queueReason: String? = null,
    val paidApproval: ProviderApprovalCard? = null
)

/**
 * Orchestrates multi-provider fallback cascading with native payload formatting,
 * circuit breaking quarantine, rate-limit backoff, and a mathematical 3-strike progress rule.
 */
class ProviderCascadeRouter(
    private val factory: ProviderFactory,
    private val classifier: ProviderErrorReader = ProviderErrorReader(),
    private val registry: ProviderDescriptorRegistry = StaticProviderDescriptorRegistry(),
    private val localHealth: () -> Boolean = { OllamaHealthProbe().probe().online },
    private val providerResolver: ((String) -> AIProvider)? = null,
    private val healthyProviderIds: (() -> Set<String>)? = null,
    private val preferredProviderIds: (() -> List<String>)? = null,
    private val localOnly: () -> Boolean = { AtroposConfig.load().runtime.localOnly },
    private val paidGate: EmergencyPaidGate = EmergencyPaidGate(),
    private val secretReader: ((String) -> String?)? = null,
    private val adapterRegistry: atropos.core.provider.adapter.ProviderAdapterRegistry = atropos.core.provider.adapter.StaticProviderAdapterRegistry(registry),
    private val astDistanceCalculator: atropos.core.verification.AstEditDistanceCalculator = atropos.core.verification.AstEditDistanceCalculator()
) {
    fun arbitrateTriModelOutputs(outA: String, outB: String, outC: String): atropos.core.verification.TriModelDisputationResult =
        astDistanceCalculator.arbitrateTriModel(outA, outB, outC)

    fun declaredFallbackChain(capability: ApiCapability): FallbackChain? =
        FallbackChainRegistry.canonicalChain(capability)

    fun completeWithCascade(prompt: String, envelope: ContextEnvelope): ProviderCascadeResult {
        val targetProvider = when {
            envelope.providerId.contains("groq", ignoreCase = true) -> "groq"
            envelope.providerId.contains("deepseek", ignoreCase = true) -> "deepseek"
            envelope.providerId.contains("gemini", ignoreCase = true) -> "gemini-2.5-flash"
            else -> envelope.providerId.ifBlank { "groq" }
        }
        return completeWithCascade(targetProvider, prompt, envelope.task, contextEnvelope = envelope)
    }

    fun completeWithCascade(
        requestedProvider: String,
        prompt: String,
        context: String,
        providerOrderOverride: List<String>? = null,
        beforeAttempt: (String) -> Unit = {},
        onFailure: (ProviderError) -> Unit = {},
        contextEnvelope: ContextEnvelope? = null,
        acceptResponse: (String) -> Boolean = { it.isNotBlank() },
        allowPaidProvider: Boolean = paidGate.status().active != null,
        /** The owner chose [requestedProvider], so the ranking only decides who comes after it. */
        askRequestedFirst: Boolean = false,
        /** The question stands as it is. Reminders about code, meant for authors of code, would change it. */
        asWritten: Boolean = false
    ): ProviderCascadeResult {
        val payloadTokens = ProviderContextWindow.estimateTokens("$prompt\n$context")
        val ranked = providerOrder(requestedProvider, providerOrderOverride, allowPaidProvider, payloadTokens)
        val chosen = requestedProvider.lowercase()
            .takeIf { askRequestedFirst && it in ranked && (allowPaidProvider || getDescriptor(it)?.isPaid() != true) }
        val order = if (chosen == null) ranked else listOf(chosen) + (ranked - chosen)
        val candidates = ArrayDeque(order)
        val errors = mutableListOf<ProviderError>()
        val blocked = mutableSetOf<String>()
        val keyAttempts = mutableMapOf<String, Int>()

        atropos.core.thinking.Thinking.detail("provider", "cascade order: " + order.joinToString(" → "))

        while (candidates.isNotEmpty()) {
            val provider = candidates.removeFirst().lowercase()
            if (provider in blocked) continue
            if (provider in NON_CHAT_ENDPOINTS || provider in NON_LLM_TOKENS || NON_LLM_TOKENS.any { provider.contains(it) }) {
                atropos.core.thinking.Thinking.detail("provider", "Isolating non-chat/non-LLM endpoint '$provider'")
                continue
            }
            if (ProviderCircuitBreaker.isQuarantined(provider)) {
                atropos.core.thinking.Thinking.detail("provider", "Skipping quarantined provider '$provider': ${ProviderCircuitBreaker.quarantineReason(provider)}")
                continue
            }

            atropos.core.thinking.Thinking.step("provider", "evaluating $provider")

            val descriptor = getDescriptor(provider)
            if (descriptor != null && !descriptor.hasCapability(ApiCapability.CHAT) &&
                !descriptor.hasCapability(ApiCapability.CODE) && !descriptor.hasCapability(ApiCapability.REPAIR)) {
                atropos.core.thinking.Thinking.detail("provider", "Isolating provider '$provider' without chat/repair capabilities")
                continue
            }

            if (descriptor != null && descriptor.hasCapability(ApiCapability.LOCAL_TOOL) && descriptor.hasCapability(ApiCapability.CHAT) && !localHealth()) {
                val error = ProviderError(provider, FailureType.CONNECTION_REFUSED, "$provider unavailable")
                errors += error
                onFailure(error)
                continue
            }

            var strike = 0
            var prevSnapshot: ExecutionSnapshot? = null

            while (strike < MathematicalRateLimitScheduler.MAX_STRIKES) {
                strike++
                atropos.core.thinking.Thinking.step("provider", "asking $provider (strike $strike of ${MathematicalRateLimitScheduler.MAX_STRIKES})")

                val activeKey = secretReader?.invoke(provider)
                    ?: FallbackChainRegistry.getActiveKey(provider)
                    ?: UniversalRequestAdapter.resolveApiKey(provider)

                val adaptedPrompt = if (asWritten) prompt else atropos.core.phase20.Phase20StructuralMetaAdapter.SHARED.adaptPrompt(provider, prompt)
                val dialectContext = ProviderPromptDialect.forProvider(provider).formatContext(context)
                val compose = { room: Int? ->
                    UniversalRequestAdapter.translate(provider, adaptedPrompt, dialectContext, apiKey = activeKey, maxTokens = room)
                }
                val formatted = compose(null)

                atropos.core.thinking.Thinking.detail("provider", "Universal Request Adapter translated payload for $provider [schema=${formatted.schemaType}, model=${formatted.model}]")

                beforeAttempt(provider)
                ActiveProvider.set(provider)

                atropos.core.thinking.Narrate.provider.lookup(provider, firstLine(adaptedPrompt), 0)
                atropos.core.thinking.Thinking.detail("provider", "$provider: sending ${adaptedPrompt.length} chars with native ${formatted.schemaType} schema")

                val startedAt = System.currentTimeMillis()
                val execResult: UniversalExecutionResult = try {
                    if (providerResolver != null) {
                        val res = providerResolver.invoke(provider).complete(adaptedPrompt, dialectContext)
                        UniversalExecutionResult.Success(provider, res, res, System.currentTimeMillis() - startedAt)
                    } else {
                        WholeAnswer().ask(provider, compose)
                    }
                } catch (failure: Exception) {
                    val universalError = UniversalErrorParser.parseAny(failure)
                    val is429 = universalError.category == UniversalErrorCategory.RATE_LIMIT_OVERLOAD ||
                        failure.message?.contains("429") == true ||
                        failure.message?.contains("rate limit", ignoreCase = true) == true
                    UniversalExecutionResult.Failure(
                        providerId = provider,
                        statusCode = universalError.httpCode ?: if (is429) 429 else 500,
                        message = failure.message ?: "$provider call failed",
                        headers = emptyMap(),
                        rawBody = universalError.raw,
                        isRateLimit = is429,
                        cause = failure
                    )
                }

                if (execResult is UniversalExecutionResult.Success && acceptResponse(execResult.text)) {
                    val elapsed = execResult.durationMs
                    ProviderCircuitBreaker.recordSuccess(provider)
                    atropos.core.thinking.Thinking.step("provider", "$provider answered in ${elapsed}ms, ${execResult.text.length} characters")
                    atropos.core.thinking.Thinking.detail("provider", "$provider said: ${firstLine(execResult.text)}")
                    return ProviderCascadeResult(provider, execResult.text, errors, contextEnvelope)
                }

                val isInvalid = execResult is UniversalExecutionResult.Success
                val outputText = if (isInvalid) (execResult as UniversalExecutionResult.Success).text else (execResult as UniversalExecutionResult.Failure).rawBody
                val currentSnapshot = ExecutionSnapshot(
                    attemptNumber = strike,
                    output = outputText,
                    error = if (isInvalid) "Response rejected by acceptance predicate" else (execResult as UniversalExecutionResult.Failure).message
                )

                val classifiedError = if (isInvalid) {
                    atropos.core.dopamine.ProviderDopamineRewardTracker.SHARED.recordFailure(provider, "provider.chat", "INVALID_RESPONSE", "Response rejected by acceptance predicate")
                    ProviderError(provider, FailureType.INVALID_RESPONSE, "$provider returned an invalid response for this request")
                } else {
                    val failure = execResult as UniversalExecutionResult.Failure
                    atropos.core.dopamine.ProviderDopamineRewardTracker.SHARED.recordFailure(provider, "provider.chat", "PROVIDER_EXECUTION_FAILURE", failure.message)
                    classifier.classify(provider, failure.cause ?: RuntimeException(failure.message))
                }

                val failureCode = if (execResult is UniversalExecutionResult.Failure) execResult.statusCode else 200
                val rawErr = if (execResult is UniversalExecutionResult.Failure) execResult.rawBody else ""
                val isCreditOrMissing = !isInvalid && (
                    failureCode == 401 || failureCode == 402 || failureCode == 404 ||
                    rawErr.contains("insufficient_quota", ignoreCase = true) ||
                    rawErr.contains("model_not_found", ignoreCase = true) ||
                    rawErr.contains("does not exist", ignoreCase = true) ||
                    classifiedError.type == FailureType.MODEL_MISSING
                )

                if (isCreditOrMissing) {
                    val reason = if (failureCode == 402) "HTTP 402 (credits exhausted)" else if (failureCode == 401) "HTTP 401 (unauthorized)" else "HTTP 404 (model missing)"
                    atropos.core.thinking.Thinking.step("provider", "$provider encountered $reason. Quarantining and skipping immediately to next provider.")
                    ProviderCircuitBreaker.quarantine(provider, reason)
                    if (failureCode == 404) ModelDiscoveryEngine.prune(provider, "HTTP 404: model missing")
                    errors.add(classifiedError)
                    onFailure(classifiedError)
                    break
                }

                val isRateLimit = !isInvalid && ((execResult as UniversalExecutionResult.Failure).isRateLimit || classifiedError.type == FailureType.RATE_LIMIT)
                if (isRateLimit) {
                    val failure = execResult as UniversalExecutionResult.Failure
                    val retryAfterSec = MathematicalRateLimitScheduler.parseRetryAfterSeconds(failure.headers, failure.rawBody.ifBlank { failure.message })
                    ProviderCircuitBreaker.quarantineUntil(provider, retryAfterSec.toLong(), "HTTP 429 rate limit backoff")
                    atropos.core.thinking.Thinking.step("provider", "HTTP 429 / OTPM rate limit on $provider: retry-after delta ${retryAfterSec}s. Sleeping ${retryAfterSec + MathematicalRateLimitScheduler.BUFFER_SECONDS}s (+10s buffer)...")
                    MathematicalRateLimitScheduler.sleepWithBuffer(retryAfterSec) { totalSec ->
                        atropos.core.thinking.Thinking.detail("provider", "Completed rate-limit backoff sleep of ${totalSec}s for $provider")
                    }
                }

                // Context length exceeded on this provider: retrying the same
                // provider cannot shrink the payload, so cascade immediately to
                // the next capable free provider instead of burning strikes.
                val isContextExceeded = execResult is UniversalExecutionResult.Failure &&
                    FallbackChainRegistry.parseError(execResult.rawBody.ifBlank { execResult.message }).category ==
                        UniversalErrorCategory.CONTEXT_EXCEEDED
                if (isContextExceeded) {
                    atropos.core.thinking.Thinking.step("provider", "$provider exceeded context length for this payload; cascading to next free provider")
                    errors.add(classifiedError)
                    onFailure(classifiedError)
                    break
                }

                if (strike == 1) {
                    prevSnapshot = currentSnapshot
                    atropos.core.thinking.Thinking.step("provider", "Strike 1 failed on $provider ($classifiedError). Retrying SAME provider for strike 2...")
                    continue
                } else if (strike == 2) {
                    val progress = MathematicalRateLimitScheduler.computeProgress(previous = prevSnapshot ?: ExecutionSnapshot(1), current = currentSnapshot)
                    atropos.core.thinking.Thinking.detail("provider", "Strike 2 evaluation for $provider: ${progress.progressFormulaSummary}")
                    if (progress.hasProgress) {
                        atropos.core.thinking.Thinking.step("provider", "Mathematical progress detected (> 0) on $provider. Granting third and final retry strike.")
                        prevSnapshot = currentSnapshot
                        continue
                    } else {
                        atropos.core.thinking.Thinking.step("provider", "No mathematical progress detected (Δ <= 0) on $provider after 2 strikes. Provider exhausted.")
                        ProviderCircuitBreaker.recordFailure(provider, "strike 2 progress failure")
                        errors.add(classifiedError)
                        onFailure(classifiedError)
                        break
                    }
                } else {
                    atropos.core.thinking.Thinking.step("provider", "Strike 3 failed on $provider. All 3 strikes exhausted.")
                    ProviderCircuitBreaker.recordFailure(provider, "strike 3 failure")
                    errors.add(classifiedError)
                    onFailure(classifiedError)
                    break
                }
            }

            blocked.add(provider)
            val lastErr = errors.lastOrNull()
            val parsedError = FallbackChainRegistry.parseError(lastErr?.cleanMessage.orEmpty())
            val decision = FallbackChainRegistry.routeNext(provider, parsedError, candidates.toList())

            when (decision.action) {
                RoutingAction.ROUTE_HIGH_CONTEXT -> {
                    // Re-rank remaining candidates so the highest-context free
                    // provider for this payload is tried next. Never promote a
                    // paid provider — hard stop before paid.
                    val remaining = candidates.filter { it !in blocked && isRouteable(it, allowPaidProvider) }
                    val reranked = FreeProviderCapabilityRanker.rankFreeFirst(remaining, payloadTokens, registry)
                    candidates.clear()
                    candidates.addAll(reranked)
                    val frontier = decision.targetProvider ?: "gemini"
                    if (frontier !in blocked && isRouteable(frontier, allowPaidProvider) && !candidates.contains(frontier)) {
                        candidates.addFirst(frontier)
                        ActiveProvider.set(frontier)
                    }
                    candidates.firstOrNull()?.let { ActiveProvider.set(it) }
                }
                RoutingAction.ROTATE_KEY -> {
                    val attempts = keyAttempts.getOrDefault(provider, 0) + 1
                    keyAttempts[provider] = attempts
                    if (attempts < 10 && FallbackChainRegistry.getActiveKey(provider) != null && isRouteable(provider, allowPaidProvider)) {
                        blocked.remove(provider)
                        candidates.addFirst(provider)
                    }
                }
                RoutingAction.NEXT_PARALLEL_PROVIDER, RoutingAction.RELIABLE_FALLBACK -> {
                    decision.targetProvider?.let { next ->
                        if (next !in blocked && !candidates.contains(next) && isRouteable(next, allowPaidProvider)) {
                            candidates.addFirst(next)
                            ActiveProvider.set(next)
                        }
                    }
                }
                RoutingAction.PIPELINE_EXHAUSTED -> {
                    candidates.clear()
                    atropos.core.thinking.Thinking.step("provider", "total pipeline failure: all configured fallback providers exhausted")
                }
            }
        }

        val cleanAggregate = if (errors.isEmpty()) "no provider completed the request" else errors.joinToString(" | ") { it.cleanMessage }
        atropos.core.thinking.Thinking.step("provider", "no provider answered; queuing for retry — $cleanAggregate")
        val retryAt: Long = System.currentTimeMillis() + 60_000L
        val paidApproval: ProviderApprovalCard? = paidApprovalAfterFreeExhaustion(cleanAggregate)
        val providerNameResult: String = if (paidApproval == null) "local_queue" else "paid_approval_required"
        val queueReasonResult: String = paidApproval?.render() ?: cleanAggregate
        val errorResponse = "No provider answered. All configured providers failed:\n$cleanAggregate\n\nIf you need a paid provider, approve it first. Otherwise check your API keys and network."
        return ProviderCascadeResult(
            providerName = providerNameResult,
            response = errorResponse,
            errors = errors,
            contextEnvelope = contextEnvelope,
            queued = paidApproval == null,
            earliestRetryEpochMs = retryAt,
            queueReason = queueReasonResult,
            paidApproval = paidApproval
        )
    }

    private fun firstLine(text: String): String {
        val line = text.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        return if (line.length <= GIST_CELLS) line else line.take(GIST_CELLS) + "…"
    }

    fun providerOrderPreview(
        requestedProvider: String,
        providerOrderOverride: List<String>? = null,
        allowPaidProvider: Boolean = paidGate.status().active != null,
        payloadTokens: Int = 0
    ): List<String> = providerOrder(requestedProvider, providerOrderOverride, allowPaidProvider, payloadTokens)

    private fun providerOrder(
        requestedProvider: String,
        providerOrderOverride: List<String>? = null,
        allowPaidProvider: Boolean = false,
        payloadTokens: Int = 0
    ): List<String> {
        if (!providerOrderOverride.isNullOrEmpty()) {
            val candidates = providerOrderOverride.map { it.trim().lowercase() }
                .filter { it.isNotBlank() && it !in NON_CHAT_ENDPOINTS && it !in NON_LLM_TOKENS && NON_LLM_TOKENS.none { tok -> it.contains(tok) } }
                .filter { !localOnly() || it == "ollama" }
                .distinct()
            val active = candidates.filter(::usable)
            val effective = if (active.isEmpty() && candidates.isNotEmpty()) candidates else active
            return FreeProviderCapabilityRanker.rankFreeFirst(effective, payloadTokens, registry)
        }

        val registeredProviders = registry.getAll()
            .filter { it.hasCapability(ApiCapability.CHAT) || it.hasCapability(ApiCapability.CODE) || it.hasCapability(ApiCapability.REPAIR) }
            .map { it.id.lowercase() }

        val configured = System.getenv("ATROPOS_PROVIDER_ORDER")
            ?.split(",")?.map { it.trim().lowercase() }?.filter { it.isNotBlank() }
            ?: preferredProviderIds?.invoke().orEmpty().ifEmpty { registeredProviders }

        val activeKeyProviders = FallbackChainRegistry.getAllActiveKeys().keys.map { it.lowercase() }
        val adapterProviders = adapterRegistry.getAll().map { it.providerId.lowercase() }
        val initialCandidates = (listOf(requestedProvider.lowercase()) + configured + activeKeyProviders + adapterProviders + registeredProviders)

        val candidates = initialCandidates
            .filter { it.isNotBlank() && it !in NON_CHAT_ENDPOINTS && it !in NON_LLM_TOKENS && NON_LLM_TOKENS.none { tok -> it.contains(tok) } }
            .filter { id ->
                val desc = getDescriptor(id)
                desc == null || desc.hasCapability(ApiCapability.CHAT) || desc.hasCapability(ApiCapability.CODE) || desc.hasCapability(ApiCapability.REPAIR)
            }
            .filter { !localOnly() || it == "ollama" }
            .distinct()
        val active = candidates.filter(::usable)
        val effective = if (active.isEmpty() && candidates.isNotEmpty()) candidates else active

        return FreeProviderCapabilityRanker.rankFreeFirst(effective, payloadTokens, registry)
    }

    /** A provider that a caller hands in needs no key of ours. */
    private fun usable(id: String): Boolean =
        !ProviderCircuitBreaker.isQuarantined(id) && (providerResolver != null || !ModelDiscoveryEngine.isPruned(id))

    private fun getDescriptor(id: String): ProviderDescriptor? {
        val clean = id.trim().lowercase(java.util.Locale.US)
        val found = registry.getById(clean)
        if (found != null) return found
        if (clean == "deepseek") {
            return registry.getById("deepseek_direct")?.copy(id = "deepseek", costMode = CostMode.FREE)
                ?: ProviderDescriptor(
                    id = "deepseek",
                    displayName = "DeepSeek",
                    costMode = CostMode.FREE,
                    quotaTier = 1,
                    capabilities = setOf(ApiCapability.CHAT, ApiCapability.CODE, ApiCapability.REPAIR, ApiCapability.PLAN),
                    requiredEnv = listOf("DEEPSEEK_API_KEY"),
                    fallbackChain = listOf("groq", "gemini", "openrouter")
                )
        }
        return null
    }

    /** A provider is routable when it is free-tier, unknown, or explicitly unlocked and paid-allowed. */
    private fun isRouteable(provider: String, allowPaid: Boolean): Boolean {
        val descriptor = getDescriptor(provider)
        return descriptor == null || descriptor.isFreeEligible() || (allowPaid && paidGate.isProviderUnlocked(provider))
    }

    private fun paidApprovalAfterFreeExhaustion(reason: String): ProviderApprovalCard? {
        if (localOnly() || healthyProviderIds == null) return null
        return ProviderPolicyGate(
            registry = registry,
            healthy = { healthyProviderIds.invoke() },
            paidGate = paidGate,
            localOnly = false
        ).paidApproval(ApiCapability.CHAT, "FREE/LOCAL cascade exhausted: $reason")
    }

    companion object {
        const val GIST_CELLS = 100
        val NON_CHAT_ENDPOINTS = setOf(
            "jina", "pinecone", "supabase", "google_drive", "cloudflare_workers",
            "github_actions", "google_cloud_free", "serpapi", "fal", "replicate"
        )
        val NON_LLM_TOKENS = setOf(
            "npm_token", "fal_ai", "fal", "serp", "serpapi", "github_token",
            "vercel_token", "atropos_bridge_port", "npm", "vercel", "bridge"
        )
        val PRIMARY_CHAT_PROVIDERS = listOf("groq", "cerebras", "sambanova", "deepseek", "gemini", "openrouter", "github_models", "ollama")

        fun createSecretReader(vault: TokenIsolationVault? = null): (String) -> String? {
            val vaultInstance = vault ?: TokenIsolationVault()
            return { envVar ->
                val envValue = System.getenv(envVar)
                if (!envValue.isNullOrBlank()) envValue else {
                    val configKeyName = envVar.lowercase().replace("_api_key", "").replace("_key", "").replace("_token", "")
                    val conf = AtroposConfig.load().keys
                    val configValue = when (configKeyName) {
                        "groq" -> conf.groq
                        "openai" -> conf.openai
                        "anthropic" -> conf.anthropic
                        "xai" -> conf.xai
                        else -> null
                    }
                    if (!configValue.isNullOrBlank()) configValue else {
                        runCatching { vaultInstance.readSecret(envVar) }.getOrNull()
                    }
                }
            }
        }
    }
}
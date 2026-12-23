/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.orchestration

import atropos.core.AtroposConfig
import atropos.core.OllamaHealthProbe
import atropos.core.ProviderErrorReader
import atropos.core.ProviderFactory
import atropos.core.paid.EmergencyPaidGate
import atropos.core.provider.ModelDiscoveryEngine
import atropos.core.provider.ProviderCascadeRouter
import atropos.core.provider.StaticProviderDescriptorRegistry

/** What came back from whoever was asked: their words, or the reason there are none. */
sealed interface WaveAnswer {
    data class Text(val author: String, val text: String) : WaveAnswer
    data class Unavailable(val reason: String) : WaveAnswer
}

/**
 * The place in a wave where something has to be understood or invented. Everything around it is
 * code: what is asked, whether the answer is kept, and whether the result works.
 */
fun interface WaveModel {
    fun ask(prompt: String, context: String): WaveAnswer
}

/** Asks the configured providers, free ones first. No answer is a refusal, never a stand-in. */
class ProviderWaveModel(private val cascade: ProviderCascadeRouter = cascadeFor(AtroposConfig.load())) : WaveModel {
    override fun ask(prompt: String, context: String): WaveAnswer {
        ModelDiscoveryEngine.ensureDiscovered()
        val result = cascade.completeWithCascade(
            ModelDiscoveryEngine.resolveActiveProvider("default"), prompt = prompt, context = context
        )
        return when {
            result.queued || result.paidApproval != null ->
                WaveAnswer.Unavailable("no provider answered: ${result.queueReason ?: result.response}")
            result.response.isBlank() -> WaveAnswer.Unavailable("provider ${result.providerName} answered nothing")
            else -> WaveAnswer.Text(result.providerName, result.response)
        }
    }

    companion object {
        fun cascadeFor(config: AtroposConfig): ProviderCascadeRouter = ProviderCascadeRouter(
            factory = ProviderFactory({ config }),
            classifier = ProviderErrorReader(),
            registry = StaticProviderDescriptorRegistry(),
            localHealth = { OllamaHealthProbe().probe().online },
            localOnly = { config.runtime.localOnly },
            paidGate = EmergencyPaidGate()
        )
    }
}

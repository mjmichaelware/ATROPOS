/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.specgraph

import atropos.core.AtroposConfig
import atropos.core.orchestration.ProviderWaveModel
import atropos.core.orchestration.WaveAnswer
import atropos.core.orchestration.asAnswer
import atropos.core.provider.ModelDiscoveryEngine
import atropos.core.provider.ProviderCascadeRouter
import atropos.core.provider.ProviderOnboardingService

/** Who answers the Foundry's questions. [notBy] are those who hold the other seat already. */
fun interface ReaderSeats {
    fun ask(seat: String, prompt: String, notBy: Set<String>): WaveAnswer
}

/**
 * The configured providers. Whoever reads should not also be the one who checks, so the other seat's
 * authors are passed over while anybody else answers. When nobody else does, the same one is asked
 * and the result says that the check was not independent.
 */
class ProviderReaderSeats(
    private val onboarding: ProviderOnboardingService = ProviderOnboardingService(),
    private val cascade: () -> ProviderCascadeRouter = {
        ProviderWaveModel.cascadeFor(AtroposConfig.load(), preferredProviderIds = { onboarding.preferredProviderIds() })
    },
    private val preferred: () -> String = {
        ModelDiscoveryEngine.ensureDiscovered()
        ModelDiscoveryEngine.resolveActiveProvider("default")
    }
) : ReaderSeats {
    private val providers by lazy { cascade() }

    override fun ask(seat: String, prompt: String, notBy: Set<String>): WaveAnswer {
        val first = preferred()
        val taken = notBy.map(String::lowercase).toSet()
        val others = if (taken.isEmpty()) emptyList() else providers.providerOrderPreview(first).filterNot { it.lowercase() in taken }
        if (others.isNotEmpty()) {
            val somebodyElse = answer(others.first(), prompt, others)
            if (somebodyElse is WaveAnswer.Text) return somebodyElse
        }
        return answer(first, prompt, null)
    }

    private fun answer(first: String, prompt: String, among: List<String>?): WaveAnswer =
        providers.completeWithCascade(first, prompt, context = "", providerOrderOverride = among, asWritten = true).asAnswer()
}

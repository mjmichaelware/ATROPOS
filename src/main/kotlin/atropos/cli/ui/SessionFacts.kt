/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.cli.ui

import atropos.cli.session.QuotaSessionTracker
import atropos.core.AtroposRepoRootLocator
import atropos.core.policy.AgentMode
import atropos.core.provider.FileQuotaLedger
import atropos.core.provider.GitRepositoryMetadataReader
import atropos.core.provider.ProviderQuotaPaths
import atropos.core.provider.StaticProviderDescriptorRegistry

/** What the pop-up windows may say about this session. A value nobody measured is null and is shown as such. */
data class SessionFacts(
    val project: String? = null,
    val branch: String? = null,
    val version: String? = null,
    val provider: String? = null,
    val agentMode: String? = null,
    /** An estimate from the length of what was sent. Nothing counts the answers yet. */
    val sentTokens: Long? = null,
    val costUsd: Double? = null,
    val costMode: String? = null,
    val requestsLeft: Int? = null,
    val tokensLeft: Int? = null
) {
    companion object {
        const val UNMEASURED = "not measured"

        fun read(provider: String, tracker: QuotaSessionTracker): SessionFacts {
            val root = AtroposRepoRootLocator.resolve()
            val registry = StaticProviderDescriptorRegistry()
            val quota = runCatching {
                FileQuotaLedger(ProviderQuotaPaths.defaultLedger(), FileQuotaLedger.seedFromDescriptors(registry)).get(provider)
            }.getOrNull()
            return SessionFacts(
                project = root.fileName?.toString(),
                branch = runCatching { GitRepositoryMetadataReader().readBranch(root).value }.getOrNull(),
                version = SessionFacts::class.java.`package`?.implementationVersion?.takeIf(String::isNotBlank) ?: "dev",
                provider = provider,
                agentMode = AgentMode.current(),
                sentTokens = tracker.estimatedTokens.toLong(),
                costUsd = tracker.estimatedCostUsd(),
                costMode = quota?.costMode?.name,
                requestsLeft = quota?.remainingRequests,
                tokensLeft = quota?.remainingTokens
            )
        }
    }
}

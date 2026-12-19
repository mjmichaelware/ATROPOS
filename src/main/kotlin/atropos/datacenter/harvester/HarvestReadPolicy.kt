package atropos.datacenter.harvester

/**
 * Read-side policy for the harvester. Reading public issues to learn from them needs no
 * maintainer consent, only a well-formed public target that is not on the operator's
 * denylist; API quota is governed separately by UnifiedPollingDaemon backpressure.
 * Posting anything back to a repository is a different act, gated by RepositoryConsentGate.
 */
class HarvestReadPolicy(private val denylist: Set<String> = emptySet()) {
    private val normalizedDenylist = denylist.map { it.lowercase() }.toSet()

    fun mayRead(repoIdentifier: String): Boolean =
        REPO_ID.matches(repoIdentifier) &&
            repoIdentifier.split('/').none { it == "." || it == ".." } &&
            !normalizedDenylist.contains(repoIdentifier.lowercase())

    private companion object {
        val REPO_ID = Regex("^[A-Za-z0-9](?:[A-Za-z0-9-]{0,38})/[A-Za-z0-9._-]{1,100}$")
    }
}

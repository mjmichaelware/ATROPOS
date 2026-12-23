package atropos.datacenter.harvester

/**
 * Repository Consent & Allowlist Gate.
 * Enforces the Harvester DAG Zero Spam / Explicit Consent law: target acquisition is
 * permitted only for repositories on the explicit owner allowlist or carrying an explicit
 * opt-in tag. Everything else is denied by default; there is no catch-all for public repos.
 * The allowlist is empty until the owner of this installation names repositories in
 * `ATROPOS_HARVEST_REPOS`, separated by commas; none is built in.
 */
class RepositoryConsentGate(
    private val explicitAllowlist: Set<String> = namedByOwner(),
    private val optInTags: Set<String> = setOf("atropos-opt-in", "ai-contributions-welcome")
) {
    private val normalizedAllowlist = explicitAllowlist.map { it.lowercase() }.toSet()
    private val normalizedOptInTags = optInTags.map { it.lowercase() }.toSet()

    fun checkConsent(platform: String, repoIdentifier: String, tags: List<String> = emptyList()): ConsentEvaluation {
        if (!REPO_ID.matches(repoIdentifier) || repoIdentifier.split('/').any { it == "." || it == ".." }) {
            return deny(platform, repoIdentifier, "Target '$repoIdentifier' is not a well-formed owner/repository identifier.")
        }

        if (normalizedAllowlist.contains(repoIdentifier.lowercase())) {
            return allow(platform, repoIdentifier, "Target '$repoIdentifier' is present on explicit owner allowlist.")
        }

        if (tags.any { normalizedOptInTags.contains(it.trim().lowercase()) }) {
            return allow(platform, repoIdentifier, "Target '$repoIdentifier' carries an explicit opt-in tag.")
        }

        return deny(platform, repoIdentifier, "Target '$repoIdentifier' has no explicit consent (not allowlisted, no opt-in tag).")
    }

    private fun allow(platform: String, repo: String, reason: String) =
        ConsentEvaluation(isAuthorized = true, platform = platform, repoIdentifier = repo, reason = reason)

    private fun deny(platform: String, repo: String, reason: String) =
        ConsentEvaluation(isAuthorized = false, platform = platform, repoIdentifier = repo, reason = reason)

    companion object {
        /** The repositories the owner of this installation named, in the order they were named. */
        fun namedByOwner(environment: Map<String, String> = System.getenv()): Set<String> =
            environment["ATROPOS_HARVEST_REPOS"].orEmpty().split(',').map(String::trim).filter(String::isNotEmpty).toSet()

        private val REPO_ID = Regex("^[A-Za-z0-9](?:[A-Za-z0-9-]{0,38})/[A-Za-z0-9._-]{1,100}$")
    }
}

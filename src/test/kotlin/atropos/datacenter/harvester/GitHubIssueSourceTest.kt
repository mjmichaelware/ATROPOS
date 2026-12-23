/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.datacenter.harvester

import atropos.core.verification.charter.Charter
import atropos.datacenter.harvester.sources.GitHubIssueSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertNotNull

@Charter(
    id = "CH-github-issue-source-01",
    guards = ["SD12-HV-01"],
    statement = "If GitHub cannot answer, then no issue is reported and the remaining quota is only what GitHub stated.",
    hit = "A repository that does not exist gives no issues and no failure.",
    miss = "Issues appear that GitHub never listed, or the whole run ends because one repository did not answer.",
    reviewBy = "2027-06-23"
)
class GitHubIssueSourceTest {

    @Test
    fun `RepositoryConsentGate authorizes explicit repo mjmichaelware ATROPOS`() {
        val gate = RepositoryConsentGate(setOf("mjmichaelware/ATROPOS"))
        val consent = gate.checkConsent("GitHub", "mjmichaelware/ATROPOS")
        assertTrue(consent.isAuthorized)
        assertTrue(consent.reason.contains("allowlist"))
    }

    @Test
    fun `GitHubIssueSource adheres to Soft-Fail Network Law on invalid target`() {
        val source = GitHubIssueSource()
        val issues = source.fetchOpenIssues("nonexistent/repo-invalid-12345")
        assertNotNull(issues)
        assertTrue(issues.isEmpty(), "Must return emptyList under Soft-Fail Network Law")
    }

    @Test
    fun `GitHubIssueSource updates quota correctly`() {
        val source = GitHubIssueSource()
        source.updateQuotaFromHeaders(remaining = 15, resetEpoch = 1234567890L)
        val quota = source.quota()
        assertEquals(15, quota.remaining)
        assertTrue(quota.isThrottled, "Should be throttled when remaining < 20")
    }
}

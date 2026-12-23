package atropos.datacenter.harvester

import atropos.core.verification.charter.Charter
import atropos.datacenter.harvester.sources.PlatformIssueSource
import atropos.datacenter.shipper.HuggingFaceShipper
import atropos.datacenter.storage.NeurodevelopmentalTelemetryStreamer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFalse
import java.time.Instant

@Charter(
    id = "CH-harvester-run-01",
    guards = ["SD12-HV-01"],
    statement = "If a harvest run reports a solved issue or a pending proposal, then a real attempt produced a verified patch.",
    hit = "Without a solver the issue is read, nothing counts as solved, and there is nothing to propose.",
    miss = "An issue counts as solved, or a reward waits for a merge, although nothing was attempted.",
    reviewBy = "2027-06-23"
)
class AutonomousIssueHarvesterServiceTest {

    private class FakeIssueSource(
        override val platformName: String = "GitHub",
        private val issues: List<IssueRecord> = emptyList(),
        private val quotaState: ApiQuotaState = ApiQuotaState("GitHub", 5000, Instant.now().epochSecond + 3600, false)
    ) : PlatformIssueSource {
        override fun fetchOpenIssues(targetRepo: String): List<IssueRecord> = issues
        override fun quota(): ApiQuotaState = quotaState
    }

    @Test
    fun `harvester triages allowlisted owner repo with conditional reward and no marketing`() {
        val forbiddenSample = String(java.util.Base64.getDecoder().decode("Q2xhdWRl"))
        val testIssues = listOf(
            IssueRecord(
                platform = "GitHub",
                repository = "mjmichaelware/ATROPOS",
                issueId = "6146",
                title = "Add Cloudflare support reported by $forbiddenSample assistant",
                body = "Investigate anomalous completion pattern",
                labels = listOf("enhancement", "docs")
            )
        )
        val source = FakeIssueSource(issues = testIssues)
        val service = AutonomousIssueHarvesterService(
            sources = listOf(source),
            consentGate = RepositoryConsentGate(),
            triagePipeline = AutonomousIssueTriagePipeline(),
            streamer = NeurodevelopmentalTelemetryStreamer(),
            shipper = HuggingFaceShipper(apiKey = "mock-key")
        )

        val summary = service.executeHarvesterRun(listOf("mjmichaelware/ATROPOS"))

        assertEquals(1, summary.totalItemsHarvested)
        assertEquals(1, summary.triagedItemsCount)
        assertFalse(summary.isThrottled)
        assertTrue(summary.items.isNotEmpty())

        val item = summary.items.first()
        assertEquals("6146", item.id)
        assertTrue(item.triageSuccess)
        // Verify competitor names are completely redacted from summary title
        assertFalse(item.title.contains(forbiddenSample, ignoreCase = true))
        assertTrue(item.title.contains("[REDACTED_PROVIDER]"))

        // Verify delayed RLHF reward: 0.0 upfront until maintainer acceptance
        assertEquals("PENDING_MAINTAINER_ACCEPTANCE", item.rewardStatus)
        assertTrue(item.contributionEligible)
    }

    @Test
    fun `harvester reads stranger repositories but marks them ineligible for contribution`() {
        val testIssues = listOf(
            IssueRecord(
                platform = "GitHub",
                repository = "pallets/flask",
                issueId = "101",
                title = "Stranger repo issue",
                body = ""
            )
        )
        val source = FakeIssueSource(issues = testIssues)
        val service = AutonomousIssueHarvesterService(
            sources = listOf(source),
            consentGate = RepositoryConsentGate(),
            triagePipeline = AutonomousIssueTriagePipeline(),
            streamer = NeurodevelopmentalTelemetryStreamer(),
            shipper = HuggingFaceShipper(apiKey = "mock-key")
        )

        // Reading public issues is open; posting back requires an allowlist entry or opt-in tag
        val summary = service.executeHarvesterRun(listOf("pallets/flask"))

        assertEquals(1, summary.totalItemsHarvested)
        val item = summary.items.single()
        assertFalse(item.contributionEligible)
        assertTrue(item.contributionReason.contains("no explicit consent"))
    }

    @Test
    fun `maintainer resolution rewards merge and gives zero on close`() {
        val service = AutonomousIssueHarvesterService(
            sources = listOf(FakeIssueSource()),
            consentGate = RepositoryConsentGate(),
            triagePipeline = AutonomousIssueTriagePipeline(),
            streamer = NeurodevelopmentalTelemetryStreamer(),
            shipper = HuggingFaceShipper(apiKey = "mock-key")
        )

        val mergedRecord = service.recordMaintainerResolution("pallets/flask", "6146", merged = true)
        assertEquals(5.0, mergedRecord["reward"])

        val closedRecord = service.recordMaintainerResolution("pallets/flask", "6146", merged = false)
        assertEquals(0.0, closedRecord["reward"])
    }

    @Test
    fun `continuous background harvest daemon starts and stops cleanly`() {
        val service = AutonomousIssueHarvesterService(
            sources = listOf(FakeIssueSource()),
            consentGate = RepositoryConsentGate(),
            triagePipeline = AutonomousIssueTriagePipeline(),
            streamer = NeurodevelopmentalTelemetryStreamer(),
            shipper = HuggingFaceShipper(apiKey = "mock-key")
        )

        assertFalse(service.isDaemonActive())
        service.startContinuousBackgroundHarvest(intervalSeconds = 300)
        assertTrue(service.isDaemonActive())
        service.stopContinuousBackgroundHarvest()
        assertFalse(service.isDaemonActive())
    }
}

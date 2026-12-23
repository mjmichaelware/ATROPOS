/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.factory

import atropos.core.project.RepositoryBinding
import atropos.core.verification.charter.Charter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@Charter(
    id = "CH-deployment-record-01",
    guards = ["SD12-AF-02"],
    statement = "If a deployment is on record, then it was really shipped, to an address that is allowed for its environment.",
    hit = "Shipping succeeds and the deployment becomes active with its platform and commit.",
    miss = "A deployment is recorded although shipping failed, or something is shipped to an address that is refused.",
    reviewBy = "2027-06-23"
)
class AppDeploymentServiceTest {

    @Test
    fun `DeploymentService deploys and retrieves active environment`() {
        val service = DeploymentService()
        val d = service.deploy(DeploymentEnvironment.LIVE, "https://atropos.app", "git-123")
        assertEquals(DeploymentEnvironment.LIVE, d.environment)
        assertEquals("https://atropos.app", d.domain)
        assertEquals(d, service.getActive(DeploymentEnvironment.LIVE))
    }

    @Test
    fun `a delivery is on record only after it was shipped`() {
        val service = DeploymentService()
        fun ship(work: () -> Unit) = service.deliver(DeploymentEnvironment.LIVE, "https://atropos.app", "c1", TargetPlatform.VERCEL, work)

        assertFailsWith<IllegalStateException> { ship { error("the service is down") } }
        assertNull(service.getActive(DeploymentEnvironment.LIVE))

        var before: Deployment? = null
        val delivered = ship { before = service.getActive(DeploymentEnvironment.LIVE) }
        assertNull(before)
        assertEquals(delivered, service.getActive(DeploymentEnvironment.LIVE))
        assertEquals(TargetPlatform.VERCEL, delivered.platform)
        assertEquals("c1", delivered.gitCommitHash)
    }

    @Test
    fun `nothing is shipped to an address that is refused`() {
        for (address in listOf("atropos.app", "http://atropos.app")) {
            var shipped = false
            assertFailsWith<IllegalArgumentException> {
                DeploymentService().deliver(DeploymentEnvironment.LIVE, address, "c1") { shipped = true }
            }
            assertFalse(shipped, address)
        }
    }

    @Test
    fun `DomainService configures HTTPS scheme`() {
        assertEquals("https://example.com", DomainService.configureHttps("example.com"))
    }

    @Test
    fun `RollbackService tracks rollback history`() {
        val service = DeploymentService()
        val rollback = RollbackService(service)
        val d1 = service.deploy(DeploymentEnvironment.LIVE, "https://atropos.app", "git-1")
        rollback.recordDeployment(d1)
        assertTrue(rollback.rollbackTo(d1.id))
    }

    @Test
    fun `RepositoryBinding stores binding configuration`() {
        val binding = RepositoryBinding(repoRoot = "/path/to/local", branch = "main")
        assertEquals("/path/to/local", binding.repoRoot)
        assertEquals("main", binding.branch)
    }

    @Test
    fun `ScheduledTaskScheduler schedules background tasks`() {
        val scheduler = ScheduledTaskScheduler()
        var run = false
        scheduler.scheduleTask("*/5 * * * *") { run = true }
        assertTrue(run)
        assertEquals(listOf("*/5 * * * *"), scheduler.getScheduledCrons())
        scheduler.shutdown()
    }

    @Test
    fun `ScheduledTaskScheduler executes delayed work on its bounded scheduler`() {
        val scheduler = ScheduledTaskScheduler()
        val completed = CountDownLatch(1)
        scheduler.scheduleBackgroundTask("background-once", 1) { completed.countDown() }
        assertTrue(completed.await(1, TimeUnit.SECONDS))
        assertEquals(listOf("background-once"), scheduler.getScheduledCrons())
        scheduler.shutdown()
    }

    @Test
    fun `ActivityMonitor logs unified pipeline parameters`() {
        val monitor = ActivityMonitor()
        monitor.recordActivity("p1", "prov1", "tool1", 42, true, "VERIFIED", "art1", "d1")
        assertEquals(1, monitor.getRecentActivities().size)
        assertTrue(monitor.getRecentActivities().first().contains("plan=p1"))
        assertEquals("prov1", monitor.getRecentRecords().single().providerId)
    }
}

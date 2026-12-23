/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.factory

import atropos.core.hierarchy.AgentRecord
import atropos.core.hierarchy.AgentStatus
import atropos.core.hierarchy.HierarchyRegistry
import atropos.core.hierarchy.HierarchyRole
import atropos.core.hierarchy.HierarchyTaskState
import atropos.core.hr.HrRouterAuditStore
import atropos.core.hr.HrRouterService
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@Charter(
    id = "CH-chain-of-command-01",
    guards = ["SD12-AF-02"],
    statement = "If a job is handed down, then each one below works inside the territory of the one above, and nobody outside that chain works there at the same time.",
    hit = "A manager gets a job inside its own director's territory, a stranger at work there stops it, and the territory is free again when the job ends.",
    miss = "A manager collides with its own director, two workers get the same files, or a finished job keeps its territory for ever.",
    reviewBy = "2027-06-23"
)
class FactoryHierarchyGateTest {
    private val registry = HierarchyRegistry()
    private val gate = FactoryHierarchyGate(registry, HrRouterService(auditStore = HrRouterAuditStore(Files.createTempDirectory("chain-"))))

    private fun dispatch(project: String, folder: String = project) =
        gate.dispatch(project, ".atropos/generated-projects/$folder", "test", listOf("synthesize"))

    @Test
    fun `everyone below a director gets the job inside the director's territory`() {
        dispatch("shop")
        assertEquals(AgentStatus.WORKING, registry.get("factory-worker-shop")?.status)
        assertEquals(".atropos/generated-projects/shop", registry.get("factory-manager-shop")?.territoryId)
        assertEquals(4, registry.taskHistory().size)
    }

    @Test
    fun `somebody at work there who is not above the worker stops the job`() {
        registry.register(
            AgentRecord("stranger", "stranger", HierarchyRole.WORKER, territoryId = ".atropos/generated-projects/shop/src", status = AgentStatus.WORKING)
        )
        assertContains(assertFailsWith<IllegalStateException> { dispatch("shop") }.message.orEmpty(), "active agent stranger")
        assertEquals(emptyList(), registry.taskHistory().filter { it.state == HierarchyTaskState.RUNNING })
    }

    @Test
    fun `a job that ended leaves its territory and can be tried again`() {
        dispatch("shop").fail("the check failed")
        dispatch("shop").awaitAudit("nobody independent has looked")
        dispatch("notes")
        assertEquals(
            listOf(HierarchyTaskState.FAILED, HierarchyTaskState.BLOCKED, HierarchyTaskState.RUNNING),
            registry.taskHistory().filter { it.contract.assigneeId.startsWith("factory-worker") }.map { it.state }
        )
    }
}

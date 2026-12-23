package atropos.cli.ui

import atropos.core.factory.FactoryAcceptanceFreeze
import atropos.core.factory.FactoryLineage
import atropos.core.factory.FactoryObligationSnapshot
import atropos.core.factory.FactoryRunHandoff
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.attribute.FileTime
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

@Charter(
    id = "CH-factory-status-01",
    guards = ["SD12-AF-02"],
    statement = "If the owner asks how the factory stands, then the answer comes from the runs in their folder.",
    hit = "No runs, an unfinished one, a failed one and a finished one each read differently and say what to do next.",
    miss = "The window shows the same lines whatever happened, or calls a run finished that has steps left.",
    reviewBy = "2027-06-23"
)
class AppFactoryPlanRendererTest {
    private val root = Files.createTempDirectory("factory-status")
    private val freeze = FactoryAcceptanceFreeze("frozen", FactoryLineage.sha256("frozen"))

    private fun run(id: String, minutes: Long, snapshot: FactoryObligationSnapshot, commit: String? = null) {
        val record = FactoryRunHandoff.write(root, id, "dag-$id", snapshot, freeze, lastGoodCommit = commit)
        Files.setLastModifiedTime(record, FileTime.from(Instant.parse("2026-12-23T10:00:00Z").plusSeconds(minutes * 60)))
    }

    private fun steps(open: Int = 0, blocked: Int = 0, failed: Int = 0, done: Int = 0, stop: String? = null) =
        FactoryObligationSnapshot(open, emptyList(), List(blocked) { "b$it" }, List(failed) { "f$it" }, List(done) { "d$it" }, stop)

    @Test
    fun `without a run it says how to start one`() {
        assertEquals("factory: no runs in this folder yet; /factory run <what to build> starts one", AppFactoryPlanRenderer().renderStatus(root))
    }

    @Test
    fun `the last run comes first, with what is left of it`() {
        run("factory-a", 1, steps(done = 4), commit = "0123456789abcdef")
        run("factory-b", 2, steps(open = 2, blocked = 1, failed = 1, done = 3, stop = "no progress"))
        val status = AppFactoryPlanRenderer().renderStatusList(root)
        assertEquals(
            listOf(
                "factory: 2 runs in this folder, 1 finished",
                "  last: factory-b not finished",
                "    steps: 3 done, 2 open, 1 failed, 1 blocked",
                "    stopped: no progress",
                "    go on: /factory resume factory-b",
                "  before: factory-a finished, commit 0123456789ab"
            ),
            status
        )
    }

    @Test
    fun `nothing left without a result is not finished, and a broken record is named`() {
        run("factory-c", 1, steps(done = 4))
        Files.createDirectories(root.resolve(".atropos/runs/factory-d"))
        Files.writeString(root.resolve(".atropos/runs/factory-d/factory-handoff.md"), "schema=factory-ha")
        val status = AppFactoryPlanRenderer().renderStatus(root)
        assertContains(status, "1 runs in this folder, 0 finished")
        assertContains(status, "not readable: factory-d")
    }
}

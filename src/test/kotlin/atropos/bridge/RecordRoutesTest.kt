/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.bridge

import atropos.bridge.http.HttpRequest
import atropos.core.auth.AuthBootResult
import atropos.core.auth.AuthBootstrap
import atropos.core.auth.AuthCascadeResolver
import atropos.core.evaluation.EvidenceKind
import atropos.core.evaluation.EvidenceStore
import atropos.core.memory.LocalMemoryStore
import atropos.core.monitor.ActivityFromMemory
import atropos.core.phase20.ImprovementProposal
import atropos.core.phase20.MetricDeclaration
import atropos.core.phase20.ObservationPeriod
import atropos.core.phase20.ProposalState
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.json.JSONObject

@Charter(
    id = "CH-record-routes-01",
    guards = ["SD12-AF-02"],
    statement = "If the engine lists evidence, changes, quarantine or precedence, then every row comes from what is stored or in force at that moment.",
    hit = "A stored proof, a changed file, a quarantined proposal and an overridden rule each appear with their own values.",
    miss = "A list is empty although something is stored, or a row is shown that nothing recorded.",
    reviewBy = "2027-06-23"
)
class RecordRoutesTest {
    private val root = Files.createTempDirectory("record-routes")
    private val at = Instant.parse("2026-08-04T00:00:00Z")
    private val authority = AuthBootstrap(root)
    private val proposals = listOf(proposal("open-1", ProposalState.OPEN), proposal("held-1", ProposalState.QUARANTINED))
    private val table = BridgeRoutes(
        proposals = { proposals },
        observationPeriods = { listOf(ObservationPeriod("router", at, 60)) },
        attestations = authority::attestations,
        cascade = { (authority.boot() as? AuthBootResult.Booted)?.let { AuthCascadeResolver().snapshot(it.layers) }.orEmpty() },
        repoRoot = root
    ).table()

    private fun proposal(id: String, state: ProposalState) = ImprovementProposal(
        id, "advisor", "summary of $id", listOf("hash"), "3%", "1%", listOf("none weaker"), listOf("core"), "low", "revert",
        MetricDeclaration("rate", 3.0, 1.0, lowerIsBetter = true), at, state
    )

    private fun read(path: String) = JSONObject(table.resolve(HttpRequest("GET", path, emptyMap(), emptyMap(), "")).body)

    private fun git(vararg arguments: String) {
        val command = listOf("git", "-c", "user.name=t", "-c", "user.email=t@example.com") + arguments
        assertEquals(0, ProcessBuilder(command).directory(root.toFile()).redirectErrorStream(true).start().also { it.inputStream.readBytes() }.waitFor())
    }

    @Test
    fun `stored evidence is listed with its kind and size`() {
        assertEquals(0, read("/v1/evidence/list").getJSONArray("items").length())
        val hash = EvidenceStore(root).put("it passed", EvidenceKind.TEST_RESULT)

        val item = read("/v1/evidence/list").getJSONArray("items").getJSONObject(0)
        assertEquals(hash, item.getString("sha256"))
        assertEquals("TEST_RESULT", item.getString("kind"))
        assertEquals(9, item.getInt("bytes"))
        assertEquals("it passed", Files.readString(root.resolve(item.getString("path"))))

        val ledger = read("/v1/evidence/ledger")
        assertEquals(1, ledger.getInt("totalObjects"))
        assertEquals(1, ledger.getJSONArray("byKind").getJSONObject(0).getInt("count"))
        assertEquals(2, ledger.getJSONArray("proposalStore").length())
    }

    @Test
    fun `changed files are listed with what changed about them`() {
        git("init", "-q")
        Files.writeString(root.resolve(".gitignore"), ".atropos/\n")
        Files.writeString(root.resolve("kept.txt"), "same")
        Files.writeString(root.resolve("edited.txt"), "12345")
        Files.writeString(root.resolve("gone.txt"), "123")
        git("add", ".")
        git("commit", "-qm", "start")
        Files.writeString(root.resolve("edited.txt"), "12345678")
        Files.delete(root.resolve("gone.txt"))
        Files.writeString(root.resolve("new.txt"), "12")

        val entries = read("/v1/delta-register").getJSONArray("entries")
        val rows = (0 until entries.length()).map { entries.getJSONObject(it) }.associateBy { it.getString("path") }
        assertEquals(setOf("edited.txt", "gone.txt", "new.txt"), rows.keys)
        assertEquals(listOf("modified", "deleted", "added"), listOf("edited.txt", "gone.txt", "new.txt").map { rows.getValue(it).getString("kind") })
        assertEquals(listOf(3, -3, 2), listOf("edited.txt", "gone.txt", "new.txt").map { rows.getValue(it).getInt("bytes") })
        assertTrue(rows.getValue("gone.txt").isNull("sha256"))
    }

    @Test
    fun `the activity is what was written down while working`() {
        val memory = LocalMemoryStore(root.resolve("memory").toFile())
        memory.rememberQueue("queue-1", "finalized", "state=COMPLETED\nattempts=1/2")
        memory.rememberSummary("chat", "not a step", "nothing")
        val activity = BridgeRoutes(activity = { ActivityFromMemory.stream(memory.all()) }, repoRoot = root).table()
            .resolve(HttpRequest("GET", "/v1/activity", emptyMap(), emptyMap(), ""))
        val events = JSONObject(activity.body).getJSONArray("events")
        assertEquals(1, events.length())
        assertEquals(listOf("node_progress", "queue-1", "COMPLETED"), listOf("stage", "subject", "outcome").map { events.getJSONObject(0).getString(it) })
    }

    @Test
    fun `only quarantined proposals are in quarantine`() {
        val quarantine = read("/v1/quarantine")
        assertEquals(1, quarantine.getInt("count"))
        assertEquals("held-1", quarantine.getJSONArray("items").getJSONObject(0).getString("id"))
        assertEquals("router", quarantine.getJSONArray("observation").getJSONObject(0).getString("subsystem"))
    }

    @Test
    fun `the documents in force and a changed one are both visible`() {
        assertEquals(false, read("/v1/authority").getBoolean("resolved"))
        Files.writeString(root.resolve("AGENTS.md"), "# Rules\n\nsecretPolicy: strict\n")
        assertEquals("AGENTS.md", read("/v1/authority").getString("source"))
        val rules = read("/v1/cascade").getJSONArray("keys")
        assertEquals("AGENTS.md", rules.getJSONObject(0).getString("heldBy"))

        Files.writeString(root.resolve("AGENTS.md"), "# Rules\n\nsecretPolicy: none\n")
        val changed = read("/v1/authority")
        assertEquals(false, changed.getBoolean("resolved"))
        assertEquals("mismatch", changed.getJSONArray("documents").getJSONObject(0).getString("state"))
    }
}

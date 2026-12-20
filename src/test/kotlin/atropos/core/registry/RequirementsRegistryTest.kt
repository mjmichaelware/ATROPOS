// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.registry

import atropos.core.governance.ChangeProposal
import atropos.core.governance.Phase20ProposalGate
import atropos.core.verification.charter.Charter
import atropos.core.verification.charter.CharterRegistry
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-requirements-registry-01",
    guards = ["SD12-RP-01"],
    statement = "If the engine needs a requirement, then it must read it from the registry shipped in the build, where every entry has a fixed schema and one plain-language sentence.",
    hit = "The shipped registry loads from the classpath, every atom a charter guards resolves from it, multi-sentence and duplicate entries are refused, and a proposal citing an unknown requirement is rejected.",
    miss = "The engine resolves an atom from a spec document, accepts a two-sentence statement or a duplicate id, or lets a proposal argue from a requirement the registry does not hold.",
    reviewBy = "2027-06-20"
)
class RequirementsRegistryTest {
    private val fp = "a".repeat(64)

    private fun entry(id: String, statement: String?, status: String = "OPEN", charter: String? = null) =
        """{"id":"$id","tier":"REQUIREMENT","statement":${statement?.let { "\"$it\"" } ?: "null"},"charterId":${charter?.let { "\"$it\"" } ?: "null"},""" +
            """"checkRef":${charter?.let { "\"x.Y\"" } ?: "null"},"sourceFingerprint":"$fp","owner":null,"status":"$status"}"""

    private fun registry(vararg entries: String) = RequirementsRegistry.parse("""{"requirements":[${entries.joinToString(",")}]}""")

    @Test
    fun `the shipped registry loads from the build and resolves every guarded atom`() {
        val shipped = RequirementsRegistry.load()
        assertEquals(emptyList(), shipped.defects())
        val guards = CharterRegistry.load(Path.of(".")).charters.flatMap { it.guards }.distinct()
        assertTrue(guards.size >= 20, "expected the repository's charters, found ${guards.size}")
        assertEquals(emptyList(), shipped.unresolved(guards))
        assertTrue(shipped.byId("SD12-RP-01")!!.statement!!.startsWith("If the engine needs a requirement"))
    }

    @Test
    fun `two sentences, a duplicate id, a missing statement and a hollow BUILT are refused`() {
        val defects = registry(
            entry("A-1", "If x, then y. And also z."),
            entry("A-2", "If x, then y."), entry("A-2", "If p, then q."),
            entry("A-3", null),
            entry("A-4", null, status = "NEEDS_STATEMENT"),
            entry("A-5", "If x, then y.", status = "BUILT")
        ).defects().map { "${it.id}: ${it.problem}" }
        assertEquals(listOf(
            "A-2: id appears more than once",
            "A-1: statement has 2 sentences; restate it as one",
            "A-3: no statement",
            "A-5: BUILT without a charter and a check"
        ), defects)
    }

    @Test
    fun `fingerprints are checked against a manifest`() {
        val r = registry(entry("A-1", "If x, then y."), entry("A-2", "If p, then q."))
        val problems = r.verifyFingerprints(mapOf("A-1" to fp, "A-2" to "b".repeat(64))).map { it.id to it.problem.substringBefore(" ") }
        assertEquals(listOf("A-2" to "fingerprint"), problems)
        assertEquals("not in the manifest", r.verifyFingerprints(emptyMap()).first().problem)
    }

    @Test
    fun `a proposal citing a requirement the registry lacks is rejected`() {
        val gate = Phase20ProposalGate(Files.createTempDirectory("registry-gate-"))
        val known = gate.evaluateProposal(ChangeProposal("p1", "worker", "Implements SD12-RP-01 more tightly", listOf("src/main/kotlin/x/Y.kt"), ""))
        assertTrue(known.isPermitted, known.rejectionReason.toString())
        val unknown = gate.evaluateProposal(ChangeProposal("p2", "worker", "Per SD99-ZZ-01 we must", listOf("src/main/kotlin/x/Y.kt"), ""))
        assertFalse(unknown.isPermitted)
        assertTrue("SD99-ZZ-01" in unknown.rejectionReason!!)
        val registryEdit = gate.evaluateProposal(ChangeProposal("p3", "worker", "tidy", listOf("src/main/resources/atropos/registry/requirements.json"), ""))
        assertTrue(registryEdit.requiresHumanReview && !registryEdit.isPermitted)
    }
}

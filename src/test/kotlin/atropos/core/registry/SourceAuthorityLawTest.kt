// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.registry

import atropos.core.governance.ChangeProposal
import atropos.core.governance.Phase20ProposalGate
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-separation-of-powers-01",
    guards = ["SD12-RP-06"],
    statement = "If a component records requirements, judges compliance or acts on proposals, then it must do only that one job and hold no write access to the other two.",
    hit = "The judge reports a tampered store document and a changed atom without writing anything, the registry is read only from the build, and the proposal gate refuses to let a proposal write the registry or the manifest.",
    miss = "The judge passes a store whose text no longer matches its fingerprints, any component writes the registry or manifest, or a proposal targeting them is permitted.",
    reviewBy = "2027-06-20"
)
class SourceAuthorityLawTest {
    private val docId = "documents/73-source-document-12.md"
    private val spec = "# SD12\n\n### SD12-RP-06 — Separation\n\nCharter A.\n\n### SD12-RP-07 — Census\n\nCharter B.\n"

    private fun store(text: String = spec): Path {
        val root = Files.createTempDirectory("spec-store-")
        Files.createDirectories(root.resolve("documents"))
        Files.writeString(root.resolve(docId), text)
        return root
    }

    private fun registryFor(text: String): RequirementsRegistry =
        RequirementsRegistry(SourceAuthorityLaw.atomSections(text).map { (id, section) ->
            Requirement(id, RequirementTier.REQUIREMENT, "If x, then y.", null, null, SourceAuthorityLaw.sha256(section.toByteArray()), null, RequirementStatus.OPEN)
        })

    private fun manifestFor(text: String) = SpecManifest(listOf(SpecDocument(docId, SourceAuthorityLaw.sha256(text.toByteArray()))))

    private fun snapshot(root: Path): Map<String, String> = Files.walk(root).use { s ->
        s.filter { Files.isRegularFile(it) }.toList().associate { root.relativize(it).toString() to SourceAuthorityLaw.sha256(Files.readAllBytes(it)) }
    }

    @Test
    fun `a store that matches the registry and manifest is upheld`() {
        val root = store()
        val verdict = SourceAuthorityLaw(registryFor(spec), manifestFor(spec)).judge(root)
        assertTrue(verdict.upheld, verdict.findings.toString())
        assertEquals(1, verdict.documentsChecked)
        assertEquals(2, verdict.atomsRecomputed)
    }

    @Test
    fun `a tampered store document and a changed atom are both reported`() {
        val root = store(spec.replace("Charter B.", "Charter B, quietly widened."))
        val verdict = SourceAuthorityLaw(registryFor(spec), manifestFor(spec)).judge(root)
        assertFalse(verdict.upheld)
        assertTrue(verdict.findings.any { it.subject == docId && "hashes to" in it.problem }, verdict.findings.toString())
        assertTrue(verdict.findings.any { it.subject == "SD12-RP-07" && "changed" in it.problem }, verdict.findings.toString())
        assertTrue(verdict.findings.none { it.subject == "SD12-RP-06" }, "an untouched atom must stay clean")
    }

    @Test
    fun `atoms the registry lacks or the store lacks are reported`() {
        val extra = spec + "\n### SD12-RP-08 — Purge\n\nCharter C.\n"
        val verdict = SourceAuthorityLaw(registryFor(spec), manifestFor(extra)).judge(store(extra))
        assertTrue(verdict.findings.any { it.subject == "SD12-RP-08" && "registry does not" in it.problem }, verdict.findings.toString())

        val missing = SourceAuthorityLaw(registryFor(extra), manifestFor(spec)).judge(store(spec))
        assertTrue(missing.findings.any { it.subject == "SD12-RP-08" && "no such atom" in it.problem }, missing.findings.toString())
    }

    @Test
    fun `the judge writes nothing to the store it judges`() {
        val root = store(spec.replace("Charter A.", "Edited."))
        val before = snapshot(root)
        SourceAuthorityLaw(registryFor(spec), manifestFor(spec)).judge(root)
        assertEquals(before, snapshot(root))
    }

    @Test
    fun `without a store the shipped registry and manifest are judged on their own`() {
        val manifest = SpecManifest.load()
        assertTrue(manifest.documents.size >= 73, "shipped manifest lists ${manifest.documents.size} documents")
        assertTrue(manifest.documents.all { it.documentId.startsWith("documents/") })
        val verdict = SourceAuthorityLaw(RequirementsRegistry.load(), manifest).judge(null)
        assertFalse(verdict.storePresent)
        assertTrue(verdict.upheld, verdict.findings.take(5).toString())
        val bad = SpecManifest(listOf(SpecDocument("../escape.txt", "XYZ"), SpecDocument("documents/a.txt", "a".repeat(64)), SpecDocument("documents/a.txt", "a".repeat(64))))
        assertEquals(setOf("../escape.txt", "documents/a.txt"), bad.defects().map { it.id }.toSet())
    }

    @Test
    fun `the gate that acts cannot let a proposal write the registry or the manifest`() {
        val gate = Phase20ProposalGate(Files.createTempDirectory("separation-gate-"))
        listOf(RequirementsRegistry.RESOURCE, SpecManifest.RESOURCE).forEach { resource ->
            val verdict = gate.evaluateProposal(ChangeProposal("p-$resource", "worker", "tidy", listOf("src/main/resources$resource"), ""))
            assertFalse(verdict.isPermitted, "a proposal must not write $resource")
            assertTrue(verdict.requiresHumanReview)
        }
        val ordinary = gate.evaluateProposal(ChangeProposal("p-ok", "worker", "tidy", listOf("docs/source/ATROPOS_Source_Doc_1.txt"), ""))
        assertTrue(ordinary.isPermitted, "docs/source is no longer an authority root: ${ordinary.rejectionReason}")
    }
}

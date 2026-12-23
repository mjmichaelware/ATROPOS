/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.dloi

import atropos.core.verification.charter.Charter
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@Charter(
    id = "CH-lakehouse-integrity-01",
    guards = ["SD12-RP-06"],
    statement = "If a lakehouse document changes after it was indexed, then DLOI must refuse lookups against it until it is re-indexed, and must never consult docs/source.",
    hit = "An unindexed corpus file is reported, a modified one is rejected with both hashes, ensureIndex repairs the index, and guarded lookups succeed only after repair.",
    miss = "A modified corpus file still answers lookups, a missing corpus passes as verified, or the check reads docs/source.",
    reviewBy = "2027-06-20"
)
class LakehouseIndexIntegrityTest {

    @Test
    fun verify_reports_no_sources_when_corpus_missing() {
        val repoRoot = Files.createTempDirectory("atropos-law-nosrc-")
        val law = LakehouseIndexIntegrity(repoRoot)
        val verdict = law.verify()

        assertTrue(verdict is LakehouseIndexIntegrity.SourceAuthorityVerdict.NoSources)
        assertTrue((verdict as LakehouseIndexIntegrity.SourceAuthorityVerdict.NoSources).reason.contains("does not exist"))
    }

    @Test
    fun verify_reports_no_sources_when_corpus_is_empty() {
        val repoRoot = Files.createTempDirectory("atropos-law-empty-")
        Files.createDirectories(LakehouseCorpus.root(repoRoot, emptyMap()))
        val law = LakehouseIndexIntegrity(repoRoot)
        val verdict = law.verify()

        assertTrue(verdict is LakehouseIndexIntegrity.SourceAuthorityVerdict.NoSources)
    }

    @Test
    fun verify_reports_unindexed_files() {
        val repoRoot = Files.createTempDirectory("atropos-law-unindexed-")
        val sourceDir = LakehouseCorpus.root(repoRoot, emptyMap())
        Files.createDirectories(sourceDir)
        Files.writeString(
            sourceDir.resolve("test.txt"),
            "Test authority document content\n",
            StandardCharsets.UTF_8
        )

        val law = LakehouseIndexIntegrity(repoRoot)
        val verdict = law.verify()

        assertTrue(verdict is LakehouseIndexIntegrity.SourceAuthorityVerdict.Verified)
        val verified = verdict as LakehouseIndexIntegrity.SourceAuthorityVerdict.Verified
        assertEquals(0, verified.verifiedDocuments.size, "no documents indexed yet")
        assertEquals(1, verified.unindexedFiles.size, "one file not yet indexed")
    }

    @Test
    fun ensure_index_builds_and_verifies_from_scratch() {
        val repoRoot = Files.createTempDirectory("atropos-law-ensure-")
        val sourceDir = LakehouseCorpus.root(repoRoot, emptyMap())
        Files.createDirectories(sourceDir)

        val content = "Phase 0: Baseline Lock\nFreeze current truth.\n"
        Files.writeString(sourceDir.resolve("test_doc.txt"), content, StandardCharsets.UTF_8)

        val law = LakehouseIndexIntegrity(repoRoot)
        val verdict = law.ensureIndex()

        assertTrue(
            verdict is LakehouseIndexIntegrity.SourceAuthorityVerdict.Verified,
            "ensureIndex must produce Verified after indexing: $verdict"
        )
        val verified = verdict as LakehouseIndexIntegrity.SourceAuthorityVerdict.Verified
        assertTrue(verified.verifiedDocuments.isNotEmpty(), "at least one doc should be verified")
        assertTrue(verified.unindexedFiles.isEmpty(), "no files should remain unindexed")
    }

    @Test
    fun verify_detects_modified_source_file() {
        val repoRoot = Files.createTempDirectory("atropos-law-modified-")
        val sourceDir = LakehouseCorpus.root(repoRoot, emptyMap())
        Files.createDirectories(sourceDir)

        val originalContent = "Phase 0: Baseline Lock\nFreeze current truth.\n"
        val sourcePath = sourceDir.resolve("test_doc.txt")
        Files.writeString(sourcePath, originalContent, StandardCharsets.UTF_8)

        // Index the original
        val indexer = SourceAuthorityIndexer(repoRoot)
        indexer.indexFile(sourcePath)

        // Verify should pass
        val law = LakehouseIndexIntegrity(repoRoot)
        val v1 = law.verify()
        assertTrue(v1 is LakehouseIndexIntegrity.SourceAuthorityVerdict.Verified, "initial verify should pass")

        // Now modify the source file
        Files.writeString(sourcePath, "MODIFIED CONTENT\nDifferent text.\n", StandardCharsets.UTF_8)

        // A changed byte is a hash mismatch, not a new authority document.
        val v2 = law.verify()
        assertTrue(
            v2 is LakehouseIndexIntegrity.SourceAuthorityVerdict.Rejected,
            "modified file must be rejected under hash-pinned authority: $v2"
        )
        val rejected = v2 as LakehouseIndexIntegrity.SourceAuthorityVerdict.Rejected
        assertTrue(rejected.mismatches.any { it.filename == "test_doc.txt" })

        // Lookups stay refused until the index is repaired on purpose.
        val address = "${rejected.mismatches.single().expectedSourceId}#1"
        val refused = DloiService(repoRoot).resolve(address)
        assertTrue(refused is DloiLookupResult.NoMatch && "verification failed" in refused.reason, "$refused")
        val repaired = law.ensureIndex()
        assertTrue(repaired is LakehouseIndexIntegrity.SourceAuthorityVerdict.Verified, "$repaired")
        assertEquals(1, repaired.verifiedDocuments.size)
    }

    @Test
    fun a_new_file_with_a_similar_name_is_not_a_modification() {
        val repoRoot = Files.createTempDirectory("atropos-law-similar-")
        val sourceDir = LakehouseCorpus.root(repoRoot, emptyMap())
        Files.createDirectories(sourceDir)
        Files.writeString(sourceDir.resolve("my_notes.txt"), "Phase 1: One\n")
        val law = LakehouseIndexIntegrity(repoRoot)
        law.ensureIndex()
        Files.writeString(sourceDir.resolve("notes.txt"), "Phase 2: Two\n")

        val verdict = law.verify()
        assertTrue(verdict is LakehouseIndexIntegrity.SourceAuthorityVerdict.Verified, "$verdict")
        assertEquals(listOf("notes.txt"), verdict.unindexedFiles.map { it.fileName.toString() })
    }

    @Test
    fun guarded_resolve_returns_no_match_when_no_sources() {
        val repoRoot = Files.createTempDirectory("atropos-law-guard-nosrc-")
        val law = LakehouseIndexIntegrity(repoRoot)
        val service = DloiService(repoRoot)
        val guard = HigZeroGuard(service)

        val result = law.guardedResolve(guard, "authority#phase_1")

        assertTrue(result is DloiLookupResult.NoMatch, "must be NoMatch when no sources exist")
    }

    @Test
    fun guarded_resolve_succeeds_after_ensure_index() {
        val repoRoot = Files.createTempDirectory("atropos-law-guard-ok-")
        val sourceDir = LakehouseCorpus.root(repoRoot, emptyMap())
        Files.createDirectories(sourceDir)

        val content = listOf(
            "AUTHORITY DOC",
            "",
            "",
            "Phase 1: Provider Activation Doctor",
            "Make providers real."
        ).joinToString("\n")
        Files.writeString(
            sourceDir.resolve("ATROPOS_CODEX_CLI_BUILD_BLUEPRINT_OVER_TIME.txt"),
            content,
            StandardCharsets.UTF_8
        )

        val law = LakehouseIndexIntegrity(repoRoot)
        // First ensure the index is built
        law.ensureIndex()

        val service = DloiService(repoRoot)
        val guard = HigZeroGuard(service)
        val result = law.guardedResolve(guard, "authority#phase_1")

        assertTrue(
            result is DloiLookupResult.Resolved,
            "guarded resolve should succeed after ensureIndex: ${(result as? DloiLookupResult.NoMatch)?.reason}"
        )
    }

    @Test
    fun spec_documents_in_docs_source_are_never_indexed() {
        val repoRoot = Files.createTempDirectory("atropos-law-specfree-")
        val specDir = repoRoot.resolve("docs/source")
        Files.createDirectories(specDir)
        Files.writeString(specDir.resolve("ATROPOS_Source_Doc_1.txt"), "Phase 1: Spec text\nMust never be addressed.\n", StandardCharsets.UTF_8)

        val verdict = LakehouseIndexIntegrity(repoRoot).ensureIndex()

        assertTrue(verdict is LakehouseIndexIntegrity.SourceAuthorityVerdict.NoSources, "docs/source must not count as a corpus: $verdict")
        assertTrue(SourceAuthorityIndexer(repoRoot).index().isEmpty(), "indexer must not read docs/source")
        assertTrue(DloiService(repoRoot).loadDocuments().isEmpty(), "nothing from docs/source may become addressable")
    }
}

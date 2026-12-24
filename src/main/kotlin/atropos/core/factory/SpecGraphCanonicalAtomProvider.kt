/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.factory

import atropos.core.AtroposRepoRootLocator
import atropos.core.planning.CanonicalAtomProvider
import atropos.core.planning.CanonicalAtomSet
import atropos.core.planning.InternalAtomDependencyModel
import atropos.core.specgraph.DocumentNotRead
import atropos.core.specgraph.ExportBundleReader
import atropos.core.thinking.Thinking
import atropos.core.thinking.ThinkingDepth
import java.nio.file.Files
import java.nio.file.Path

/**
 * Supplies the planner with what a reader understood of a text.
 *
 * The factory side of [CanonicalAtomProvider]. Planning declares the need;
 * this satisfies it, so planning never imports the factory.
 */
class SpecGraphCanonicalAtomProvider(
    private val repoRoot: Path = AtroposRepoRootLocator.resolve(),
    private val atomizer: SpecGraphAtomizer = SpecGraphAtomizer(),
    /** Who read the text, and what came of it. Recorded for every source, whether or not it succeeded. */
    private val evidenceSink: (String) -> Unit = { line -> Thinking.stream.emit(ThinkingDepth.L2, line) }
) : CanonicalAtomProvider {

    override fun atomsFor(
        projectId: String,
        sourcePath: String,
        content: String,
        promptFingerprint: String,
        promptSpans: String
    ): CanonicalAtomSet {
        inspectVerifiedExport(repoRoot)?.let(evidenceSink)
        val atomization = atomizer.atomizeToRecords(repoRoot, content, promptFingerprint)
        evidenceSink("specgraph source=$sourcePath ${atomization.evidenceLine}")
        if (!atomization.usable) throw DocumentNotRead("$sourcePath: ${atomization.evidenceLine}")

        val staged = InternalAtomDependencyModel.withStageDependencies(
            atomization.atoms.map { record ->
                record.toInternalAtom(
                    projectId = projectId,
                    documentId = atomization.documentId,
                    promptFingerprint = promptFingerprint,
                    promptSpans = promptSpans,
                    sourceDocumentSha256 = atomization.sourceSha256
                    // Line 3 of one text has nothing to do with line 3 of another.
                ).copy(sectionId = "$sourcePath:${record.sectionId}", sourceCoordinates = "$sourcePath:${record.sourceCoordinates}")
            }
        )
        return CanonicalAtomSet(
            atoms = staged,
            provenance = "canonical_specgraph document=${atomization.documentId} " +
                "atoms=${staged.size} source_sha256=${atomization.sourceSha256} " +
                InternalAtomDependencyModel.render(staged)
        )
    }

    /**
     * Consume an already-exported, verified SpecGraph handoff when one is
     * available. Export ingestion is optional: a missing or invalid export is
     * an explicit soft-fail and the text is read as usual. The reader and
     * [atropos.core.specgraph.HandoffDagTranslator]
     * stay the sole owners of bundle verification and graph translation.
     */
    private fun inspectVerifiedExport(repoRoot: Path): String? {
        val configured = System.getenv("ATROPOS_SPECGRAPH_EXPORT")
            ?.trim()
            ?.takeIf(String::isNotBlank)
            ?.let { Path.of(it) }
        val candidate = configured ?: repoRoot.resolve(".atropos/specgraph/export")
        val normalized = candidate.toAbsolutePath().normalize()
        if (!Files.isDirectory(normalized)) {
            // Silent only when nobody asked for an export. A configured path
            // that is not there is a real soft failure and gets a line; the
            // default path simply not existing is the ordinary case.
            return if (configured != null) {
                "specgraph_export SKIPPED_SOFT_FAIL:missing path=${normalized.fileName}"
            } else {
                null
            }
        }
        val (reader, verification) = ExportBundleReader.openOrExplain(normalized)
        if (reader == null) {
            return "specgraph_export SKIPPED_SOFT_FAIL:${verification.failures.firstOrNull() ?: "unusable"}"
        }
        val translation = reader.executionDag(repoRoot)
        return "specgraph_export ${translation?.evidenceLine() ?: "SKIPPED_SOFT_FAIL:handoff_missing"}"
    }
}

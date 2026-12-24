/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.factory

import atropos.core.specgraph.DocumentNotRead
import atropos.core.specgraph.DocumentReader
import atropos.core.specgraph.DocumentReading
import atropos.core.specgraph.ReadingKinds
import java.nio.file.Path

/**
 * What a text asks for, as the atoms the engine plans with.
 *
 * A model reads it, through the Foundry that checks every answer. When nobody could read it there
 * are no atoms and the evidence line says why. Nothing counts words in its place.
 */
class SpecGraphAtomizer(
    private val read: (Path, String) -> DocumentReading = { root, text -> DocumentReader(root).read(text) }
) {
    /** The evidence line only, for a research report. */
    fun atomize(repoRoot: Path, source: String, promptFingerprint: String): String =
        atomizeToRecords(repoRoot, source, promptFingerprint).evidenceLine

    fun atomizeToRecords(repoRoot: Path, source: String, promptFingerprint: String): CanonicalAtomization {
        val reading = try {
            read(repoRoot, source)
        } catch (refused: DocumentNotRead) {
            return CanonicalAtomization(emptyList(), "", "", "$NOT_READ${refused.message.orEmpty().replace('\n', ' ')}")
        }
        val ids = reading.atoms.associate { it.number to it.id }
        val atoms = reading.workable.map { atom ->
            CanonicalAtomRecord(
                id = atom.id,
                dimension = ReadingKinds.dimension(atom.kinds).name,
                sectionId = atom.coordinates,
                sourceCoordinates = atom.coordinates,
                dependencies = atom.needs.mapNotNull(ids::get).filter { it != atom.id }.distinct(),
                territory = emptyList(),
                statement = atom.statement,
                confidence = atom.ways.joinToString("+")
            )
        }.distinctBy { it.id }
        val documentId = "doc-${reading.sourceSha256.take(16)}"
        val evidence = if (atoms.isEmpty()) "$NOT_READ" + "the text asks for nothing (${reading.questions.size} questions open)" else
            "PASS:canonical_specgraph_atomizer atom_count=${atoms.size} source_sha256=${reading.sourceSha256} " +
                "readers=${reading.readers.joinToString(",")} witnesses=${reading.witnesses.joinToString(",")} " +
                "independent=${reading.independent} questions=${reading.questions.size} disputed=${reading.disputed.size} prompt_fingerprint=$promptFingerprint"
        return CanonicalAtomization(atoms, reading.sourceSha256, documentId, evidence)
    }

    companion object {
        const val NOT_READ = "SKIPPED_SOFT_FAIL:not read: "
    }
}

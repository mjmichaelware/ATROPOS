/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.factory

import atropos.core.planning.AtomDimension
import atropos.core.planning.InternalAtom

/** One demand as a reader understood it, on its way from the reading into a plan. */
data class CanonicalAtomRecord(
    val id: String,
    val dimension: String,
    val sectionId: String,
    val sourceCoordinates: String,
    val dependencies: List<String>,
    val territory: List<String>,
    val statement: String,
    /**
     * Which of the readings found it. An atom that only one of them saw is worth a second look, so
     * the node's lineage shows it. Nothing here acts on it; that belongs to a gate.
     */
    val confidence: String = ""
) {
    /**
     * Converts to the shape the existing planner consumes.
     *
     * Mapping into [InternalAtom] rather than teaching the authority graph and
     * the synthesizer about a second atom type: those two already know how to
     * build a graph and turn it into executable nodes, and a parallel path
     * through them would be a duplicate planner.
     */
    fun toInternalAtom(
        projectId: String,
        documentId: String,
        promptFingerprint: String,
        promptSpans: String,
        sourceDocumentSha256: String
    ): InternalAtom = InternalAtom(
        id = id,
        projectId = projectId,
        documentId = documentId,
        sectionId = sectionId,
        dimension = dimensionOrDefault(dimension),
        statement = statement,
        sourceCoordinates = sourceCoordinates,
        dependencies = dependencies,
        territory = territory,
        promptFingerprint = promptFingerprint,
        promptSpans = promptSpans,
        sourceDocumentSha256 = sourceDocumentSha256
    )

    companion object {
        /**
         * An unrecognised dimension becomes [AtomDimension.FUNCTIONAL_CONTRACT]: an ordinary atom that
         * still passes every gate and is just not specially classified. Refusing the whole plan over
         * one unknown label would be worse.
         */
        fun dimensionOrDefault(raw: String): AtomDimension =
            AtomDimension.entries.firstOrNull {
                it.name.equals(raw.trim().replace('-', '_').replace(' ', '_'), ignoreCase = true)
            } ?: AtomDimension.FUNCTIONAL_CONTRACT
    }
}

/**
 * What one reading produced.
 *
 * @param atoms empty when nobody could read the text or it asks for nothing. [evidenceLine] says
 *   which of the two, and why. There is nothing to plan from then.
 */
data class CanonicalAtomization(
    val atoms: List<CanonicalAtomRecord>,
    val sourceSha256: String,
    val documentId: String,
    val evidenceLine: String
) {
    val usable: Boolean get() = atoms.isNotEmpty()
}

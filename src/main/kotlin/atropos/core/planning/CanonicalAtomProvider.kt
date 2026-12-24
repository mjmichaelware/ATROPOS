/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.planning

/**
 * Where the atoms for a plan come from.
 *
 * Declared here, in planning, rather than planning importing the factory. The
 * planner states what it needs — atoms for this text — and something else
 * supplies them. Reversing that would make the planner depend on the app
 * factory, which is backwards: planning is the lower layer.
 */
fun interface CanonicalAtomProvider {

    /**
     * What [content] asks for. Throws when nobody could read it: a plan made from anything else
     * would look like one that was understood.
     */
    fun atomsFor(
        projectId: String,
        sourcePath: String,
        content: String,
        promptFingerprint: String,
        promptSpans: String
    ): CanonicalAtomSet
}

/** @param provenance who read the text and what came of it, for the plan's evidence. Never inferred later. */
data class CanonicalAtomSet(
    val atoms: List<InternalAtom>,
    val provenance: String
)

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.planning

import atropos.core.dag.OrderWithoutCircles

/**
 * Adds the edges a text does not state.
 *
 * A reader finds what a text says or means about order. Beyond that, edges come
 * from [AtomStage]: within a section, implementation waits on the contract and
 * verification waits on the implementation.
 *
 * Scoped to the section deliberately. Two sections of a document describe
 * different requirements and have no inherent order; joining them would
 * serialise work that can genuinely run in parallel and would invent a
 * dependency the source never stated.
 */
object InternalAtomDependencyModel {

    /**
     * [atoms] with their stage dependencies filled in.
     *
     * Dependencies already present came from the text and outrank anything
     * inferred from structure, so an inferred edge that would close a circle
     * with them is left out.
     *
     * Only ids present in [atoms] are emitted. A dependency on an atom that was
     * never created would block its dependant forever, which is worse than the
     * missing edge it was meant to add.
     */
    fun withStageDependencies(atoms: List<InternalAtom>): List<InternalAtom> {
        val place = atoms.withIndex().associate { (position, atom) -> atom.id to position }
        val order = OrderWithoutCircles(atoms.size)
        atoms.forEachIndexed { position, atom -> atom.dependencies.mapNotNull(place::get).forEach { order.add(position, it) } }
        val bySectionAndStage: Map<Pair<String, AtomStage>, List<String>> = atoms
            .groupBy { it.sectionId to AtomStage.of(it.dimension) }
            .mapValues { (_, group) -> group.map { it.id } }

        atoms.forEachIndexed { position, atom ->
            val predecessorStage = AtomStage.predecessorOf(AtomStage.of(atom.dimension))
            val inherited = predecessorStage
                ?.let { bySectionAndStage[atom.sectionId to it] }
                .orEmpty()

            // A stage with no atoms in this section is skipped rather than
            // reached past. A section with no contract atom should let its
            // implementation start, not wait on a node that does not exist --
            // but a section whose contract exists must never be bypassed.
            val resolved = inherited.ifEmpty {
                predecessorStage
                    ?.let { AtomStage.predecessorOf(it) }
                    ?.let { bySectionAndStage[atom.sectionId to it] }
                    .orEmpty()
            }

            resolved.mapNotNull(place::get).forEach { order.add(position, it) }
        }
        return atoms.mapIndexed { position, atom -> atom.copy(dependencies = order.before(position).map { atoms[it].id }) }
    }

    /**
     * The plan's shape as one line, for evidence.
     *
     * Reports edges as well as nodes because "12 nodes" was the number being
     * recorded while the edge count was zero, and a node count alone cannot
     * distinguish a plan from a pile.
     */
    fun render(atoms: List<InternalAtom>): String {
        val edges = atoms.sumOf { it.dependencies.size }
        val roots = atoms.count { it.dependencies.isEmpty() }
        return "nodes=${atoms.size} edges=$edges roots=$roots " +
            "stages=" + AtomStage.entries.joinToString(",") { stage ->
                stage.name.lowercase() + ":" + atoms.count { AtomStage.of(it.dimension) == stage }
            }
    }
}

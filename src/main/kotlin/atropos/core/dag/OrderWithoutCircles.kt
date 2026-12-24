/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.dag

/**
 * What has to come before what, among [size] things known by their position. A need that would close
 * a circle is left out, because everything on a circle would wait for ever. Put the surest needs in first.
 */
class OrderWithoutCircles(size: Int) {
    private val before = List(size) { linkedSetOf<Int>() }

    /** False when [later] cannot wait for [earlier], since that one already waits for it. */
    fun add(later: Int, earlier: Int): Boolean {
        if (reaches(earlier, later)) return false
        before[later] += earlier
        return true
    }

    fun before(position: Int): Set<Int> = before[position]

    private fun reaches(from: Int, to: Int): Boolean {
        val seen = mutableSetOf(from)
        val open = ArrayDeque(seen)
        while (open.isNotEmpty()) {
            val here = open.removeLast()
            if (here == to) return true
            before[here].forEach { if (seen.add(it)) open += it }
        }
        return false
    }

    companion object {
        /**
         * The needs of [ids], each named by its id in [needs], without circles and without names nobody has.
         * A need that points back in the order of the text is surer than one that points ahead.
         * Of several things with one id the first is meant.
         */
        fun among(ids: List<String>, needs: List<List<String>>): List<List<Int>> {
            val place = mutableMapOf<String, Int>()
            ids.forEachIndexed { position, id -> place.putIfAbsent(id, position) }
            val stated = needs.flatMapIndexed { later, names -> names.mapNotNull(place::get).map { later to it } }
            val order = OrderWithoutCircles(ids.size)
            val (back, ahead) = stated.partition { (later, earlier) -> earlier < later }
            (back + ahead).forEach { (later, earlier) -> order.add(later, earlier) }
            return ids.indices.map { order.before(it).sorted() }
        }
    }
}

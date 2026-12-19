// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.oversight

import java.math.BigInteger
import java.security.MessageDigest

/** One overseer chosen for a changed node, and what they share that makes them competent. */
data class Babysitter(val overseer: String, val shared: Set<String>)

/** Who was paired with whom in a rotation, so recent pairings can be excluded. */
data class Rotation(val commitSha: String, val pairs: Set<Pair<String, String>>)

/**
 * SD12-TT-09. Draws overseers for a changed node like a jury: candidates must share data,
 * files or laws with it, sit on a different branch, have a different author, and not have
 * been paired with it in the last two rotations. Among them a lottery weighted by how much
 * they share is seeded with the commit SHA, so nobody can predict the draw before the
 * commit exists, and anyone can reproduce it afterwards.
 */
class BabysitterAssignment(
    private val shared: (String, String) -> Set<String>,
    private val branchOf: (String) -> String,
    private val authorOf: (String) -> String?,
    private val recent: List<Rotation> = emptyList()
) {
    fun candidates(node: String, all: List<String>): List<Babysitter> {
        val excludedPairs = recent.takeLast(2).flatMap { it.pairs }.toSet()
        return all.asSequence()
            .filter { it != node && branchOf(it) != branchOf(node) }
            .filter { authorOf(it) == null || authorOf(it) != authorOf(node) }
            .filter { (node to it) !in excludedPairs && (it to node) !in excludedPairs }
            .map { Babysitter(it, shared(node, it)) }
            .filter { it.shared.isNotEmpty() }
            .sortedWith(compareByDescending<Babysitter> { it.shared.size }.thenBy { it.overseer })
            .toList()
    }

    /** Draws [count] overseers without replacement, weighted by shared resources, seeded by [commitSha]. */
    fun draw(node: String, all: List<String>, commitSha: String, count: Int = 2, exclude: Set<String> = emptySet()): List<Babysitter> {
        require(commitSha.length >= 7) { "the draw needs the commit SHA, which does not exist before the commit" }
        val pool = candidates(node, all).filter { it.overseer !in exclude }.toMutableList()
        val chosen = mutableListOf<Babysitter>()
        var round = 0
        while (chosen.size < count && pool.isNotEmpty()) {
            val weights = pool.map { it.shared.size.toLong() }
            var ticket = seed(commitSha, node, round++).mod(BigInteger.valueOf(weights.sum())).toLong()
            val pick = pool.indices.first { i -> (ticket < weights[i]).also { if (!it) ticket -= weights[i] } }
            chosen += pool.removeAt(pick)
        }
        return chosen
    }

    private fun seed(sha: String, node: String, round: Int): BigInteger =
        BigInteger(1, MessageDigest.getInstance("SHA-256").digest("$sha|$node|$round".toByteArray()))
}

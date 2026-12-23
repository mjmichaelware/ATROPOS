/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.verification

/**
 * SD7-T-143: Concolic path-condition collector and SMT inversion engine.
 * Inverts a branch predicate, written as an SMT-LIB term, and asks the solver whether any input
 * reaches the other side. A new branch is only claimed when the solver answers Sat.
 */
data class PathCondition(
    val branchId: String,
    val predicate: String,
    val taken: Boolean
)

data class ConcolicInversionResult(
    val originalBranchCount: Int,
    val invertedBranchId: String,
    val invertedPredicate: String,
    val smtLibQuery: String,
    val candidateInputs: Map<String, Any>,
    val coversNewBranch: Boolean
)

class ConcolicPathInversion(
    private val maxDepthBound: Int = 32,
    private val solver: Z3SolverBridge = Z3SolverBridge()
) {

    fun invert(path: String): String {
        val conditions = parsePathConditions(path)
        if (conditions.isEmpty()) return "; empty path"
        val lastIdx = (conditions.size - 1).coerceAtMost(maxDepthBound - 1)
        val inverted = invertPath(conditions, lastIdx)
        return inverted.smtLibQuery
    }

    fun invertPath(conditions: List<PathCondition>, targetBranchIndex: Int): ConcolicInversionResult {
        require(conditions.isNotEmpty()) { "a path needs at least one branch condition" }
        val bounded = conditions.take(maxDepthBound)
        val targetIdx = targetBranchIndex.coerceIn(0, bounded.lastIndex)
        val target = bounded[targetIdx]

        // The branch that was not taken already holds `not p`; its other side is `p`.
        val invertedPredicate = if (target.taken) "(not ${target.predicate})" else target.predicate
        val symbols = bounded.take(targetIdx + 1)
            .flatMap { SYMBOL.findAll(it.predicate).map { m -> m.value }.toList() }
            .filterNot { it in RESERVED }.distinct().sorted()

        val smtQuery = buildString {
            appendLine("; SMT-LIB v2 Concolic Path Inversion Query")
            appendLine("(set-logic QF_LRA)")
            symbols.forEach { appendLine("(declare-const $it Real)") }
            // Assert all prefix conditions unchanged
            for (i in 0 until targetIdx) {
                val cond = bounded[i]
                val sign = if (cond.taken) cond.predicate else "(not ${cond.predicate})"
                appendLine("(assert $sign)")
            }
            // Assert target condition inverted
            appendLine("(assert $invertedPredicate)")
            appendLine("(check-sat)")
            appendLine("(get-model)")
        }

        val candidateInputs = mapOf(
            "branchId" to target.branchId,
            "targetPredicate" to invertedPredicate
        )

        return ConcolicInversionResult(
            originalBranchCount = bounded.size,
            invertedBranchId = target.branchId,
            invertedPredicate = invertedPredicate,
            smtLibQuery = smtQuery,
            candidateInputs = candidateInputs,
            coversNewBranch = solver.checkSat(smtQuery) is SmtResult.Sat
        )
    }

    private fun parsePathConditions(raw: String): List<PathCondition> {
        val lines = raw.lines().map { it.trim() }.filter { it.isNotBlank() }
        val conditions = mutableListOf<PathCondition>()
        for ((idx, line) in lines.withIndex()) {
            val taken = !line.startsWith("!")
            val pred = line.removePrefix("!").trim()
            conditions.add(PathCondition("branch_$idx", pred, taken))
        }
        return conditions
    }

    private companion object {
        val SYMBOL = Regex("""(?<![\w.])[A-Za-z_]\w*""")
        val RESERVED = setOf("and", "or", "not", "xor", "true", "false", "ite", "distinct")
    }
}

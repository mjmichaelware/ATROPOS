// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.tree

/** One clause of a parent's charter and the child node that is responsible for it. */
data class Duty(val duty: String, val by: String)

/** The result of evaluating a parent node: children green, duties covered, drill ready. */
data class ParentEvaluation(val nodeId: String, val passed: Boolean, val reason: String)

/**
 * SD12-TT-06. A parent proves its children together cover its whole charter by listing each
 * clause of the charter as a duty assigned to a child. A parent with no duties, a duty given
 * to a node that is not its child, or a child that carries no duty is a coverage gap.
 */
object ParentDuties {
    fun gaps(node: PurposeNode): List<String> = buildList {
        if (node.children.isEmpty()) return@buildList
        if (node.duties.isEmpty()) {
            add("${node.id} lists no duties, so its children are not shown to cover its charter")
            return@buildList
        }
        val childIds = node.children.map { it.id }.toSet()
        node.duties.filter { it.by !in childIds }.forEach { add("${node.id} duty '${it.duty}' is assigned to ${it.by}, which is not its child") }
        node.duties.filter { it.duty.isBlank() }.forEach { add("${node.id} has a blank duty for ${it.by}") }
        (childIds - node.duties.map { it.by }.toSet()).forEach { add("${node.id} child $it carries no duty of its parent") }
    }

    fun treeGaps(tree: VerificationTree): List<String> = tree.root.flatten().flatMap { gaps(it) }
}

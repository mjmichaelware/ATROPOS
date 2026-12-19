// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.oversight

import atropos.core.verification.tree.PurposeNode
import atropos.core.verification.tree.TreeOwnership
import atropos.core.verification.tree.VerificationTree
import java.nio.file.Files
import java.nio.file.Path

/**
 * SD12-TT-09. What two capabilities share: packages one imports from the other (files and
 * data), and laws or atoms both are guarded by (laws). Only nodes that share something can
 * contradict each other, so only they are candidates to oversee each other.
 */
class SharedResources(private val tree: VerificationTree, private val repoRoot: Path,
                      private val guardsOf: (String) -> Set<String> = { emptySet() }) {
    private val ownership = TreeOwnership(tree, repoRoot)
    private val capabilities: List<PurposeNode> = tree.root.flatten().filter { it.children.isEmpty() && it.owns.isNotEmpty() }

    private val packagesOf: Map<String, Set<String>> by lazy {
        val map = mutableMapOf<String, MutableSet<String>>()
        ownership.productionFiles().forEach { file ->
            val owner = ownership.ownerOf(file) ?: return@forEach
            packageOf(file)?.let { map.getOrPut(owner) { mutableSetOf() }.add(it) }
        }
        map
    }

    private val importsOf: Map<String, Set<String>> by lazy {
        val map = mutableMapOf<String, MutableSet<String>>()
        ownership.productionFiles().forEach { file ->
            val owner = ownership.ownerOf(file) ?: return@forEach
            read(file).lineSequence().filter { it.startsWith("import ") }
                .map { it.removePrefix("import ").substringBefore(" as ").trim().substringBeforeLast('.') }
                .forEach { map.getOrPut(owner) { mutableSetOf() }.add(it) }
        }
        map
    }

    /** Named resources [a] and [b] share; empty means they cannot conflict. */
    fun between(a: String, b: String): Set<String> = buildSet {
        val pa = packagesOf[a].orEmpty()
        val pb = packagesOf[b].orEmpty()
        importsOf[a].orEmpty().filter { it in pb }.forEach { add("imports:$it") }
        importsOf[b].orEmpty().filter { it in pa }.forEach { add("imports:$it") }
        (guardsOf(a) intersect guardsOf(b)).forEach { add("law:$it") }
    }

    fun capabilityIds(): List<String> = capabilities.map { it.id }

    /** The pillar a capability sits under; overseers must come from a different one. */
    fun branchOf(nodeId: String): String = nodeId.substringBefore('.')

    private fun packageOf(file: String): String? =
        read(file).lineSequence().firstOrNull { it.startsWith("package ") }?.removePrefix("package ")?.trim()

    private fun read(file: String): String = runCatching { Files.readString(repoRoot.resolve(file)) }.getOrDefault("")
}

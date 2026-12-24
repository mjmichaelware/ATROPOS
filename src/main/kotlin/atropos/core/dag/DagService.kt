package atropos.core.dag

import atropos.core.AtroposRepoRootLocator
import java.security.MessageDigest
import java.nio.charset.StandardCharsets
import java.nio.file.Path

/**
 * The graph of what was asked for. Everything is read from the store each time, so that all who
 * hold a service see the same graph.
 */
class DagService(
    private val store: DagStore = DagStore(),
    private val repoRoot: Path = AtroposRepoRootLocator.resolve()
) {
    fun addNode(node: DAGNode): DAGNode {
        val hashed = hashed(node)
        store.saveNode(hashed)
        return hashed
    }

    fun getNode(id: String): DAGNode? = getAllNodes().firstOrNull { it.id == id }

    fun getAllNodes(): List<DAGNode> = store.loadNodes()

    /** What [document] asks for now. A demand that was there before keeps its state. */
    fun putDemands(document: String, demands: List<DAGNode>) {
        val known = getAllNodes().associateBy { it.id }
        replace(document, demands.map { it.copy(document = document, state = known[it.id]?.state ?: it.state) }, known)
    }

    /** What a check found: demand and state, by the words of the demand. The needs that are known stay. */
    fun markDemands(document: String, found: Map<DAGNode, DAGNodeState>) {
        val known = getAllNodes().associateBy { it.id }
        replace(document, found.map { (node, state) -> (known[node.id] ?: node).copy(document = document, state = state) }, known)
    }

    /**
     * Demands that [document] no longer makes leave the graph. So do entries without words: nobody
     * read them out of a text, and nothing could ever show that they are done.
     */
    private fun replace(document: String, nodes: List<DAGNode>, known: Map<String, DAGNode>) {
        val now = nodes.distinctBy { it.id }.map(::hashed)
        val ids = now.map { it.id }.toSet()
        store.replaceNodes(known.values.filter { it.wording.isNotEmpty() && it.document != document && it.id !in ids } + now)
    }

    /** How much of it is still to be done, or null while nobody has read what is asked for. */
    fun hig(): HIGReport? = getAllNodes().takeIf { it.isNotEmpty() }?.let { nodes ->
        HIGReport.compute(nodes.map { node ->
            ExtractedRequirement(
                canonicalWording = node.wording,
                implementationState = if (node.state == DAGNodeState.COMPLETED) ImplementationState.IMPLEMENTED else ImplementationState.ABSENT
            )
        })
    }

    fun runnableNodes(): List<DAGNode> {
        val states = getAllNodes().associate { it.id to it.state }
        return getAllNodes().filter { node -> node.isRunnable() && node.dependencies.all { states[it] == DAGNodeState.COMPLETED } }
    }

    fun detectCycles(): List<List<String>> {
        val all = getAllNodes().associateBy { it.id }
        val cycles = mutableListOf<List<String>>()
        val visited = mutableSetOf<String>()
        val inStack = mutableSetOf<String>()

        fun dfs(nodeId: String, path: MutableList<String>) {
            if (nodeId in inStack) {
                val cycleStart = path.indexOf(nodeId)
                if (cycleStart >= 0) {
                    cycles += path.subList(cycleStart, path.size) + nodeId
                }
                return
            }
            if (nodeId in visited) return
            visited += nodeId
            inStack += nodeId
            path += nodeId
            all[nodeId]?.dependencies?.forEach { dfs(it, path) }
            path.removeAt(path.lastIndex)
            inStack.remove(nodeId)
        }

        for (id in all.keys) {
            if (id !in visited) dfs(id, mutableListOf())
        }
        return cycles.distinct()
    }

    fun dagSnapshot(): DAG {
        val all = getAllNodes()
        return DAG(
            nodes = all.associateBy { it.id },
            sourceDocumentIds = store.loadDocuments().map { it.id },
            version = (store.loadDocuments().maxOfOrNull { it.version } ?: 0) + 1,
            sourceFingerprint = DAG.fingerprint(*all.map { it.hash }.toTypedArray())
        )
    }

    private fun hashed(node: DAGNode): DAGNode {
        val input = node.requirementId + node.dependencies.joinToString(",") + node.state.name + node.implementationFiles.joinToString(",")
        val digest = MessageDigest.getInstance("SHA-256")
        return node.copy(hash = digest.digest(input.toByteArray(StandardCharsets.UTF_8)).joinToString("") { "%02x".format(it) }.take(16))
    }
}

// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.tree

import atropos.core.dag.DAG
import atropos.core.dag.DAGNode
import atropos.core.dag.DAGNodeState
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest

enum class TreeLevel { VISION, PILLAR, CAPABILITY, SUB_CAPABILITY, ATOM_CHECK, LAW }

/** One purpose node: named after what it is for, owning files by glob, carrying its charter. */
data class PurposeNode(
    val id: String,
    val level: TreeLevel,
    val title: String,
    val statement: String,
    val owns: List<String>,
    val children: List<PurposeNode>,
    /** SD12-TT-06: each clause of a parent's charter, and the child that carries it. */
    val duties: List<Duty> = emptyList()
) {
    fun flatten(): List<PurposeNode> = listOf(this) + children.flatMap { it.flatten() }
}

/**
 * SD12-TT-04. The purpose tree: vision, pillars, capabilities, atom checks and laws. It reuses the
 * engine's DAG model ([toDag]) rather than adding a second graph, and enforces the span rules:
 * at most [MAX_CHILDREN] direct children and at most [MAX_OVERSIGHT] nodes under any overseer.
 * Evaluation is bottom-up: a node may be judged only when everything beneath it is green.
 */
class VerificationTree(val root: PurposeNode, val scope: List<String>, val raw: String) {
    val nodes: Map<String, PurposeNode> = root.flatten().associateBy { it.id }

    fun violations(): List<String> = buildList {
        val all = root.flatten()
        all.groupBy { it.id }.filterValues { it.size > 1 }.keys.forEach { add("duplicate node id $it") }
        for (node in all) {
            if (node.children.size > MAX_CHILDREN) add("${node.id} has ${node.children.size} children (max $MAX_CHILDREN)")
            val under = node.flatten().size - 1
            if (under > MAX_OVERSIGHT) add("${node.id} oversees $under nodes (max $MAX_OVERSIGHT)")
            if (CONDITIONAL_OPENERS.none { node.statement.trimStart().startsWith(it, ignoreCase = true) }) add("${node.id} charter is not an if-then sentence")
            if (FILE_NAME.containsMatchIn(node.title)) add("${node.id} is named after a file, not a purpose")
            for (child in node.children) if (child.level.ordinal < node.level.ordinal) add("${child.id} sits above its parent's level")
        }
    }

    /**
     * SD12-TT-06: a parent runs only after its children are green, and then must pass its own
     * assembled drill clean and catch the drill's injected fault.
     */
    fun evaluate(nodeId: String, states: Map<String, DAGNodeState>, drills: DrillCatalog = DrillCatalog.DEFAULT): ParentEvaluation {
        val node = nodes[nodeId] ?: return ParentEvaluation(nodeId, false, "unknown node")
        if (!evaluable(nodeId, states)) return ParentEvaluation(nodeId, false, "a descendant is not green")
        if (node.children.isEmpty()) return ParentEvaluation(nodeId, true, "leaf")
        val coverage = ParentDuties.gaps(node)
        if (coverage.isNotEmpty()) return ParentEvaluation(nodeId, false, coverage.joinToString("; "))
        val drill = drills.forNode(nodeId) ?: return ParentEvaluation(nodeId, false, "no assembled drill")
        val outcome = DrillRunner.run(drill)
        return ParentEvaluation(nodeId, outcome.ready, outcome.summary)
    }

    /** True when every descendant of [nodeId] is COMPLETED in [states]; leaves are always evaluable. */
    fun evaluable(nodeId: String, states: Map<String, DAGNodeState>): Boolean {
        val node = nodes[nodeId] ?: return false
        return node.flatten().drop(1).all { states[it.id] == DAGNodeState.COMPLETED }
    }

    /** The same tree expressed in the engine's DAG model; a parent depends on its children. */
    fun toDag(): DAG = DAG(
        id = "verification-tree",
        nodes = root.flatten().associate { node ->
            node.id to DAGNode(
                id = node.id, requirementId = node.id,
                parentIds = root.flatten().filter { p -> p.children.any { it.id == node.id } }.map { it.id },
                children = node.children.map { it.id }, dependencies = node.children.map { it.id },
                implementationFiles = node.owns
            )
        },
        sourceFingerprint = fingerprint()
    )

    fun fingerprint(): String = MessageDigest.getInstance("SHA-256")
        .digest(raw.toByteArray(StandardCharsets.UTF_8)).joinToString("") { "%02x".format(it) }

    companion object {
        /** A charter is conditional: "If …, then …", or the owner's "Given …, … must …". */
        val CONDITIONAL_OPENERS = listOf("If ", "Given ")

        const val MAX_CHILDREN = 5
        const val MAX_OVERSIGHT = 150
        const val DEFAULT_PATH = ".atropos/verification-tree.json"
        private val FILE_NAME = Regex("""\.(kt|kts|ts|tsx|py|java)\b""")

        fun load(repoRoot: Path, relative: String = DEFAULT_PATH): VerificationTree? {
            val file = repoRoot.resolve(relative)
            if (!Files.isRegularFile(file)) return null
            return parse(Files.readString(file))
        }

        fun parse(json: String): VerificationTree {
            val obj = JSONObject(json)
            val scope = obj.optJSONArray("scope")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
            return VerificationTree(node(obj.getJSONObject("root")), scope, json)
        }

        private fun node(o: JSONObject): PurposeNode {
            val owns = o.optJSONArray("owns")
            val kids = o.optJSONArray("children")
            return PurposeNode(
                id = o.getString("id"), level = TreeLevel.valueOf(o.getString("level")),
                title = o.getString("title"), statement = o.optString("statement"),
                owns = owns?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty(),
                children = kids?.let { a -> (0 until a.length()).map { node(a.getJSONObject(it)) } }.orEmpty(),
                duties = o.optJSONArray("duties")?.let { a ->
                    (0 until a.length()).map { a.getJSONObject(it).let { d -> Duty(d.getString("duty"), d.getString("by")) } }
                }.orEmpty()
            )
        }
    }
}

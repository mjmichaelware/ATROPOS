// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.tree

import atropos.core.registry.RequirementsRegistry
import atropos.core.verification.charter.CharterCensus
import java.util.TreeMap

enum class AuthorityKind { PURPOSE_NODE, ATOM, LAW, CHARTER }

/** The single canonical record for one atom, law, purpose node or charter, with every name it goes by. */
data class AuthorityRecord(
    val id: String,
    val kind: AuthorityKind,
    val title: String,
    val treeNode: String?,
    val aliases: Set<String> = emptySet(),
    val supersedes: Set<String> = emptySet(),
    val paths: Set<String> = emptySet(),
    val symbols: Set<String> = emptySet()
)

/** What a lookup resolves to: the record, its place in the purpose tree, and who watches it now. */
data class AuthorityHit(val record: AuthorityRecord, val treePath: List<String>, val babysitters: List<String>)

/**
 * SD12-TT-08. One authority record per subject, reachable by ID, alias, superseded ID, path,
 * symbol or law in O(log n) through a balanced search tree ([TreeMap]). Registering a key that
 * already points at a different record is refused, so a renamed or duplicated ID can never
 * resolve to two records. (The hippocampal index in the data center indexes trajectories; this
 * indexes authority, so the two do not overlap.)
 */
class AtomAuthorityIndex(
    private val tree: VerificationTree? = null,
    private val ownership: TreeOwnership? = null,
    private val babysittersOf: (String) -> List<String> = { emptyList() }
) {
    private val records = TreeMap<String, AuthorityRecord>()
    private val keys = TreeMap<String, String>()

    fun register(record: AuthorityRecord) {
        val prior = records[record.id]
        require(prior == null || prior == record) { "authority ${record.id} is already registered with different content" }
        val wanted = buildList {
            add("id:${record.id}")
            record.aliases.forEach { add("alias:$it") }
            record.supersedes.forEach { add("superseded:$it") }
            record.paths.forEach { add("path:$it") }
            record.symbols.forEach { add("symbol:$it") }
            if (record.kind == AuthorityKind.LAW) add("law:${record.id}")
        }
        for (key in wanted) {
            val owner = keys[key]
            require(owner == null || owner == record.id) { "$key already resolves to $owner; refusing a second authority ${record.id}" }
        }
        records[record.id] = record
        wanted.forEach { keys[it] = record.id }
    }

    /** Resolves [query] as an ID, alias, superseded ID, law, path or symbol, in that order. */
    fun lookup(query: String): AuthorityHit? {
        val id = listOf("id:", "alias:", "superseded:", "law:", "path:", "symbol:")
            .firstNotNullOfOrNull { keys[it + query] }
            ?: ownership?.ownerOf(query)
            ?: return null
        val record = records[id] ?: return null
        return AuthorityHit(record, treePath(record.treeNode ?: record.id), babysittersOf(record.id))
    }

    fun size(): Int = records.size

    private fun treePath(nodeId: String): List<String> {
        val root = tree?.root ?: return emptyList()
        fun search(node: PurposeNode, trail: List<String>): List<String>? {
            val here = trail + node.id
            if (node.id == nodeId) return here
            return node.children.firstNotNullOfOrNull { search(it, here) }
        }
        return search(root, emptyList()).orEmpty()
    }

    companion object {
        /** Builds the index from the purpose tree and the charters that guard atoms and laws. */
        fun build(tree: VerificationTree, ownership: TreeOwnership, charters: CharterCensus,
                  babysittersOf: (String) -> List<String> = { emptyList() },
                  registry: RequirementsRegistry? = runCatching { RequirementsRegistry.load() }.getOrNull()): AtomAuthorityIndex {
            val index = AtomAuthorityIndex(tree, ownership, babysittersOf)
            tree.root.flatten().forEach { node ->
                index.register(AuthorityRecord(node.id, AuthorityKind.PURPOSE_NODE, node.title, node.id))
            }
            charters.charters.groupBy { it.id }.forEach { (id, same) ->
                index.register(AuthorityRecord(id, AuthorityKind.CHARTER,
                    "${same.first().file}#${same.first().scope}: ${same.first().statement}", null))
            }
            charters.charters.flatMap { it.guards }.distinct().forEach { guard ->
                if (index.lookup(guard) == null) {
                    val kind = if (LAW.matches(guard)) AuthorityKind.LAW else AuthorityKind.ATOM
                    // SD12-RP-01: an atom's title is its registry statement; the spec text is never read.
                    index.register(AuthorityRecord(guard, kind, registry?.byId(guard)?.statement ?: guard, null))
                }
            }
            return index
        }

        private val LAW = Regex("""^(INV-\d{3}|LAW-.+|P20-H\d{2})$""")
    }
}

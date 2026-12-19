// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.claims

import atropos.core.verification.tree.PurposeNode
import atropos.core.verification.tree.TreeLevel
import org.json.JSONObject
import java.nio.file.Files
import java.nio.file.Path

/**
 * SD12-TT-05. Loads `src/main/resources/atropos/registry/claims.json` and reports every
 * claim that is not yet backed by confirmed links, resolvable glossary symbols and a check.
 */
class ClaimRegistry(val claims: List<ProseClaim>) {

    fun defects(resolve: (String) -> Boolean): List<ClaimDefect> = buildList {
        claims.groupBy { it.id }.filterValues { it.size > 1 }.keys.forEach {
            add(ClaimDefect(it, ClaimDefectKind.DUPLICATE_ID, "claim id used more than once"))
        }
        for (c in claims) {
            if (!ID.matches(c.id)) add(ClaimDefect(c.id, ClaimDefectKind.BAD_ID, "expected <DOC>-C-<nnn>"))
            if (c.glossary.isEmpty()) add(ClaimDefect(c.id, ClaimDefectKind.EMPTY_GLOSSARY, "no variable is mapped to code"))
            c.glossary.forEach { (term, symbol) ->
                if (!resolve(symbol)) add(ClaimDefect(c.id, ClaimDefectKind.UNRESOLVED_SYMBOL, "'$term' -> $symbol does not exist"))
            }
            if (c.links.isEmpty()) add(ClaimDefect(c.id, ClaimDefectKind.NO_LINKS, "no governed atoms or files"))
            c.links.forEach { l ->
                when {
                    l.confirmedBy != null && l.confirmedBy == l.proposedBy ->
                        add(ClaimDefect(c.id, ClaimDefectKind.SELF_CONFIRMED, "${l.target} confirmed by its proposer ${l.proposedBy}"))
                    l.confirmedBy == null -> add(ClaimDefect(c.id, ClaimDefectKind.UNCONFIRMED_LINK, "${l.target} awaits a different role"))
                }
            }
            if (c.check.isNullOrBlank()) add(ClaimDefect(c.id, ClaimDefectKind.NO_CHECK, "no behavioural check on worked examples"))
        }
    }

    /** One LAW node per claim; its children are the governed targets, which it babysits (SD12-TT-09). */
    fun lawNodes(): List<PurposeNode> = claims.map { c ->
        PurposeNode(
            id = c.id,
            level = TreeLevel.LAW,
            title = c.document,
            statement = c.statement,
            owns = emptyList(),
            children = emptyList()
        )
    }

    /** Targets a claim governs once confirmed; these are the nodes its LAW node babysits. */
    fun governed(claimId: String): List<String> =
        claims.firstOrNull { it.id == claimId }?.links?.filter { it.confirmed }?.map { it.target }.orEmpty()

    companion object {
        const val RELATIVE_PATH = "src/main/resources/atropos/registry/claims.json"
        private val ID = Regex("""^[A-Z][A-Z0-9]{1,5}-C-\d{3}$""")

        fun load(repoRoot: Path): ClaimRegistry {
            val file = repoRoot.resolve(RELATIVE_PATH)
            return if (Files.isRegularFile(file)) parse(Files.readString(file)) else ClaimRegistry(emptyList())
        }

        fun parse(json: String): ClaimRegistry {
            val arr = JSONObject(json).getJSONArray("claims")
            return ClaimRegistry((0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val g = o.optJSONObject("glossary") ?: JSONObject()
                val links = o.optJSONArray("links")
                ProseClaim(
                    id = o.getString("id"),
                    document = o.getString("document"),
                    statement = o.getString("statement"),
                    glossary = g.keySet().associateWith { g.getString(it) },
                    links = (0 until (links?.length() ?: 0)).map { j ->
                        val l = links!!.getJSONObject(j)
                        ClaimLink(
                            target = l.getString("target"),
                            evidence = LinkEvidence.valueOf(l.getString("evidence")),
                            proposedBy = l.getString("proposedBy"),
                            confirmedBy = l.optString("confirmedBy").ifBlank { null }
                        )
                    },
                    check = o.optString("check").ifBlank { null }
                )
            })
        }
    }
}

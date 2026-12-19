// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.claims

import atropos.ast.AstSymbol
import atropos.ast.AstSymbolGraph
import atropos.ast.AstSymbolKind
import java.nio.file.Path

/**
 * SD12-TT-05. Proposes claim links deterministically from code structure only: the files that
 * define each glossary symbol, and the files whose executable code references it. Prose
 * keywords are never consulted, so a claim cannot be linked to a file because the file's
 * comments happen to mention the formula. Every proposal is unconfirmed; a different role
 * confirms it.
 */
class ClaimLinkProposer(
    private val repoRoot: Path,
    private val graph: AstSymbolGraph = AstSymbolGraph(repoRoot)
) {
    private val symbols: List<AstSymbol> by lazy { graph.build() }

    /** True when [symbol] (a class, top-level function, or `Class.member`) is declared in code. */
    fun resolves(symbol: String): Boolean = definition(symbol) != null

    fun propose(claim: ProseClaim, proposer: String): List<ClaimLink> {
        val links = linkedMapOf<String, ClaimLink>()
        for (symbol in claim.glossary.values.distinct()) {
            val owner = definition(symbol) ?: continue
            val definingFile = relative(owner.file)
            links.putIfAbsent(definingFile, ClaimLink(definingFile, LinkEvidence.DEFINES_GLOSSARY_SYMBOL, proposer))
            graph.findCallers(owner.qualifiedName).forEach { caller ->
                val file = relative(caller.file)
                links.putIfAbsent(file, ClaimLink(file, LinkEvidence.CALLS_GLOSSARY_SYMBOL, proposer))
            }
        }
        return links.values.toList()
    }

    private fun definition(symbol: String): AstSymbol? {
        val declared = symbols.filter { it.kind != AstSymbolKind.FILE }
        declared.firstOrNull { it.qualifiedName == symbol }?.let { return it }
        val owner = symbol.substringBeforeLast('.', "")
        val member = symbol.substringAfterLast('.')
        if (owner.isEmpty()) return null
        val ownerSymbol = declared.firstOrNull { it.qualifiedName == owner } ?: return null
        val source = runCatching { ownerSymbol.file.toFile().readText() }.getOrDefault("")
        val declaresMember = Regex("""\b(fun|val|var)\s+(`?)${Regex.escape(member)}\2\b""").containsMatchIn(source)
        return if (declaresMember) ownerSymbol else null
    }

    private fun relative(file: Path): String =
        runCatching { repoRoot.relativize(file) }.getOrDefault(file).toString().replace('\\', '/')
}

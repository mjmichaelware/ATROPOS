// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.auditor.range

/**
 * Mirrors ledger_claims.py (SD12-AF-07): a range that claims completion in a ledger must change
 * code, and every atom ID on a claiming line must be named by a code-changing commit in the range.
 */
object LedgerClaimCheck : RangeCheck {
    override val gateModule = "ledger_claims"
    private val LEDGERS = setOf("docs/PROGRESS_LEDGER.md", ".atropos/ledger/events.jsonl")
    private val CLAIM = Regex("""\b(VERIFIED|COMPLETE[D]?|certified|GREEN|100\s?%)\b""", RegexOption.IGNORE_CASE)
    private val ATOM = Regex("""\bSD\d+-[A-Z]{1,4}\d?-\d{2,3}\b""")

    override fun check(diff: RangeDiff): List<RangeFinding> {
        val paths = diff.files.map { it.path }
        val claims = paths.filter { it in LEDGERS }.associateWith { p -> diff.addedLines(p).filter { CLAIM.containsMatchIn(it) } }
        val claimed = claims.filterValues { it.isNotEmpty() }.keys
        if (claimed.isEmpty()) return emptyList()
        if (paths.none(RangeDiff::isCode)) {
            return claimed.map { RangeFinding("ledger-claim-without-code", it, true, "completion claimed in the ledger, but this range changes no code file") }
        }
        val messages = codeCommitMessages(diff)
        return claimed.flatMap { path ->
            claims.getValue(path).flatMap { line -> ATOM.findAll(line).map { it.value } }.toSortedSet()
                .filter { atom -> !Regex("""\b${Regex.escape(atom)}\b""").containsMatchIn(messages) }
                .map { RangeFinding("ledger-claim-unbalanced", path, true, "$it is claimed done, but no commit in this range that changes code names it") }
        }
    }

    private fun codeCommitMessages(diff: RangeDiff): String =
        diff.git("rev-list", "${diff.base}..${diff.head}").orEmpty().split(Regex("""\s+""")).filter { it.isNotBlank() }.mapNotNull { sha ->
            val changed = diff.git("diff-tree", "--no-commit-id", "--name-only", "-r", "--root", sha).orEmpty().split(Regex("""\s+"""))
            if (changed.any(RangeDiff::isCode)) diff.git("log", "-1", "--format=%B", sha) else null
        }.joinToString("\n")
}

// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.balance

import atropos.core.doctor.reachability.CodeMask
import atropos.core.policy.BoundedProcessRunner
import java.nio.file.Path

/**
 * SD12-AF-07. Balances a [CompletionClaim] against the repository, like double-entry bookkeeping:
 * a claim is accepted only when every counterpart exists.
 *  1. the commit exists;
 *  2. its diff changes code inside the declared territory and no code outside it;
 *  3. every named symbol appears on an added line of real code (comments and strings masked out);
 *  4. every named check was recorded failing at an ancestor commit and passing at this commit.
 */
class ClaimBalancer(
    private val repoRoot: Path,
    private val ledger: CheckLedger = CheckLedger.at(repoRoot),
    private val runner: BoundedProcessRunner = BoundedProcessRunner()
) {

    fun balance(claim: CompletionClaim): ClaimBalance {
        val missing = mutableListOf<String>()
        if (claim.territory.isEmpty()) missing += "no territory declared"
        if (claim.namedSymbols.isEmpty()) missing += "no named symbols"
        if (claim.checkIds.isEmpty()) missing += "no checks named"
        val commit = git("rev-parse", "--verify", "--quiet", "${claim.commit}^{commit}")?.trim()
        if (commit.isNullOrEmpty()) return ClaimBalance(claim, missing + "commit ${claim.commit} does not exist")

        val changes = DiffAdditions.parse(git("show", "--format=", "--unified=0", "--no-color", "--no-renames", commit).orEmpty())
        val code = changes.keys.filter(::isCode)
        val inside = code.filter { path -> claim.territory.any { TerritoryPattern.matches(it, path) } }
        if (claim.territory.isNotEmpty()) {
            if (inside.isEmpty()) missing += "commit changes no code inside territory ${claim.territory}"
            (code - inside.toSet()).forEach { missing += "code written outside territory: $it" }
        }

        val realLines = inside.flatMap { path ->
            val source = git("show", "$commit:$path") ?: return@flatMap emptyList()
            val masked = CodeMask.mask(source, hashComments = path.endsWith(".py") || path.endsWith(".sh")).lines()
            changes.getValue(path).mapNotNull { masked.getOrNull(it - 1) }
        }
        claim.namedSymbols.filter { symbol ->
            val word = Regex("""(?<![\w$])${Regex.escape(symbol)}(?![\w$])""")
            realLines.none { word.containsMatchIn(it) }
        }.forEach { missing += "named symbol '$it' is not on any added line of real code in territory" }

        claim.checkIds.forEach { id -> checkHistory(id, commit)?.let { missing += it } }
        return ClaimBalance(claim, missing)
    }

    /** Null when [checkId] went red before [commit] and is green at it; otherwise why not. */
    private fun checkHistory(checkId: String, commit: String): String? {
        val outcomes = ledger.outcomes(checkId)
        val here = outcomes.filter { commit.startsWith(it.commit) }.sortedBy { it.at }
        val latest = here.lastOrNull() ?: return "check $checkId has no recorded run at $commit"
        if (!latest.passed) return "check $checkId is red at $commit"
        val firstPass = here.first { it.passed }
        val wasRed = outcomes.asSequence()
            .filter { !it.passed && !commit.startsWith(it.commit) && it.at < firstPass.at }
            .take(MAX_ANCESTRY_PROBES)
            .any { isAncestor(it.commit, commit) }
        return if (wasRed) null else "check $checkId was never recorded red before $commit (green-only checks prove nothing)"
    }

    private fun isAncestor(candidate: String, commit: String): Boolean =
        runner.run(listOf("git", "merge-base", "--is-ancestor", candidate, commit), repoRoot).exitCode == 0

    private fun git(vararg args: String): String? {
        val result = runner.run(listOf("git", *args), repoRoot)
        return if (result.exitCode == 0) result.stdout else null
    }

    companion object {
        private const val MAX_ANCESTRY_PROBES = 32
        private val CODE_EXT = setOf("kt", "kts", "java", "ts", "tsx", "js", "jsx", "mjs", "py", "rs", "go", "swift", "sh")
        private val EXCLUDED = Regex("""(^|/)(node_modules|vendor|dist|build|\.next|generated|gradle/wrapper)/""")

        /** The same definition of "code" the CI gate uses (scripts/ci/anti_fake/diff_range.py). */
        fun isCode(path: String): Boolean =
            path.substringAfterLast('.', "") in CODE_EXT && !EXCLUDED.containsMatchIn(path) && !path.endsWith(".min.js")
    }
}

/** Added line numbers per file, read from a zero-context unified diff. */
object DiffAdditions {
    private val HUNK = Regex("""^@@ -\d+(?:,\d+)? \+(\d+)(?:,(\d+))? @@""")

    fun parse(diff: String): Map<String, List<Int>> {
        val out = linkedMapOf<String, MutableList<Int>>()
        var current: MutableList<Int>? = null
        for (line in diff.lines()) {
            when {
                line.startsWith("+++ ") -> current = line.removePrefix("+++ ").takeIf { it != "/dev/null" }
                    ?.removePrefix("b/")?.let { out.getOrPut(it) { mutableListOf() } }
                line.startsWith("@@") -> HUNK.find(line)?.let { m ->
                    val start = m.groupValues[1].toInt()
                    val count = m.groupValues[2].ifEmpty { "1" }.toInt()
                    current?.addAll(start until start + count)
                }
            }
        }
        return out
    }
}

/** A territory entry: a path, a directory prefix, or a glob with `*` and `**`. */
object TerritoryPattern {
    fun matches(entry: String, path: String): Boolean {
        val e = entry.trim().removePrefix("./")
        if (e.isEmpty()) return false
        if ('*' !in e) return path == e.trimEnd('/') || path.startsWith(e.trimEnd('/') + "/")
        val regex = e.split("**").joinToString(".*") { part -> part.split('*').joinToString("[^/]*") { Regex.escape(it) } }
        return Regex(regex).matches(path)
    }
}

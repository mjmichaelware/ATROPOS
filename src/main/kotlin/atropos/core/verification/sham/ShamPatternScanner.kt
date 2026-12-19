// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.sham

/** The four shapes a function takes when it only looks like it does work. */
enum class ShamPattern { UNUSED_PARAMETER, LITERAL_RETURN, SAME_VALUE_BRANCHES, EMPTY_OVERRIDE }

data class ShamDefect(val line: Int, val function: String, val pattern: ShamPattern, val message: String)

/**
 * SD12-AF-02. Static half of the sham detector. A function that takes inputs and answers with a
 * constant, ignores a parameter, gives the same answer on every branch, or overrides a contract
 * with nothing is reported. The scanner reads masked code, so a parameter named only inside a
 * comment is still unused, while one used in a string template counts as used.
 */
object ShamPatternScanner {
    private val LITERAL = Regex(
        """^(?:return\s+)?(?:true|false|null|Unit|-?\d+(?:\.\d+)?[fFdDlL]?|"[^"$\\]*"|'.'|""" +
            """emptyList\(\)|emptyMap\(\)|emptySet\(\)|listOf\(\)|mapOf\(\)|setOf\(\)|emptySequence\(\)|""" +
            """[A-Z]\w*\.[A-Z_][A-Z0-9_]*)$"""
    )
    private val IF_ELSE = Regex("""\bif\s*\([^)]*\)\s*(\S[^\n]*?)\s+else\s+(\S[^\n]*)$""")
    private val WHEN_ARM = Regex("""->\s*([^\n{}]+)""")

    fun scan(source: String): List<ShamDefect> = KotlinFunctions.parse(source).flatMap { check(it) }

    private fun check(f: KotlinFunction): List<ShamDefect> {
        val out = mutableListOf<ShamDefect>()
        val body = f.maskedBody.trim()
        val literalView = f.usageBody.trim()
        if (f.isOverride && (body.isEmpty() || body == "Unit")) {
            out += ShamDefect(f.line, f.name, ShamPattern.EMPTY_OVERRIDE, "override ${f.name} does nothing")
            return out
        }
        if (f.params.isNotEmpty() && isLiteral(literalView)) {
            out += ShamDefect(f.line, f.name, ShamPattern.LITERAL_RETURN, "${f.name} takes ${f.params.joinToString()} but always returns ${literalView.removePrefix("return").trim()}")
        }
        if (!f.isOverride && !f.suppressesUnused && f.name != "main") {
            f.params.filter { p -> !Regex("""\b${Regex.escape(p)}\b""").containsMatchIn(f.usageBody) }.forEach { p ->
                out += ShamDefect(f.line, f.name, ShamPattern.UNUSED_PARAMETER, "${f.name} never reads parameter $p")
            }
        }
        sameValueBranches(literalView)?.let { v ->
            out += ShamDefect(f.line, f.name, ShamPattern.SAME_VALUE_BRANCHES, "every branch of ${f.name} yields $v")
        }
        return out
    }

    private fun isLiteral(body: String): Boolean {
        val statements = body.lines().map { it.trim() }.filter { it.isNotEmpty() }
        return statements.size == 1 && LITERAL.matches(statements.single())
    }

    private fun sameValueBranches(body: String): String? {
        body.lines().forEach { line ->
            IF_ELSE.find(line.trim())?.let { m ->
                val a = m.groupValues[1].trim()
                val b = m.groupValues[2].trim()
                if (a == b && LITERAL.matches(a)) return a
            }
        }
        val whenStart = Regex("""\bwhen\b[^{]*\{""").find(body) ?: return null
        val arms = WHEN_ARM.findAll(body.substring(whenStart.range.last)).map { it.groupValues[1].trim() }.toList()
        return arms.distinct().singleOrNull()?.takeIf { arms.size >= 2 && LITERAL.matches(it) }
    }
}

// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.sham

/** One Kotlin function as the sham scanner sees it: its header, parameters and body text. */
data class KotlinFunction(
    val name: String,
    val line: Int,
    val params: List<String>,
    val isOverride: Boolean,
    val suppressesUnused: Boolean,
    val expressionBody: Boolean,
    /** Body with comments and string contents masked; used for structure. */
    val maskedBody: String,
    /** Body with comments removed but strings kept, so `"$name"` counts as a use of `name`. */
    val usageBody: String
)

/**
 * SD12-AF-02. Finds `fun` declarations with bodies. Header and body boundaries are found on the
 * masked text, so braces and `fun` inside strings or comments never split a function.
 */
object KotlinFunctions {
    private val HEADER = Regex("""\bfun\s+(?:<[^>]*>\s*)?(?:[\w.]+\.)?(`[^`]+`|\w+)\s*\(""")

    fun parse(source: String): List<KotlinFunction> {
        val (masked, withStrings) = mask(source)
        return HEADER.findAll(masked).mapNotNull { m -> function(masked, withStrings, m) }.toList()
    }

    /**
     * Two views of the source with identical length and offsets: the first blanks comments and
     * string contents, the second blanks only comments. Quotes stay so literals stay visible.
     */
    internal fun mask(source: String): Pair<String, String> {
        val code = source.toCharArray()
        val usage = source.toCharArray()
        var i = 0
        fun blank(arr: CharArray, at: Int) { if (arr[at] != '\n') arr[at] = ' ' }
        while (i < source.length) {
            val c = source[i]
            when {
                source.startsWith("//", i) -> while (i < source.length && source[i] != '\n') { blank(code, i); blank(usage, i); i++ }
                source.startsWith("/*", i) -> {
                    val end = source.indexOf("*/", i + 2).let { if (it < 0) source.length else it + 2 }
                    while (i < end) { blank(code, i); blank(usage, i); i++ }
                }
                source.startsWith("\"\"\"", i) -> {
                    val end = source.indexOf("\"\"\"", i + 3).let { if (it < 0) source.length else it }
                    i += 3
                    while (i < end) { blank(code, i); i++ }
                    i += 3
                }
                c == '"' || c == '\'' -> {
                    i++
                    while (i < source.length && source[i] != c && source[i] != '\n') {
                        if (source[i] == '\\' && i + 1 < source.length) { blank(code, i); i++ }
                        blank(code, i); i++
                    }
                    i++
                }
                else -> i++
            }
        }
        return String(code) to String(usage)
    }

    private fun function(masked: String, usage: String, m: MatchResult): KotlinFunction? {
        val open = m.range.last
        val close = matching(masked, open, '(', ')') ?: return null
        var i = close + 1
        while (i < masked.length && masked[i] != '{' && masked[i] != '=' && masked[i] != '\n') i++
        if (i < masked.length && masked[i] == '\n') {
            val rest = masked.substring(i).trimStart()
            if (!rest.startsWith("{") && !rest.startsWith("=")) return null
            i = masked.indexOf(rest[0], i)
        }
        if (i >= masked.length) return null
        val (start, end, expression) = if (masked[i] == '{') {
            val stop = matching(masked, i, '{', '}') ?: return null
            Triple(i + 1, stop, false)
        } else {
            var from = i + 1
            while (from < masked.length && masked[from].isWhitespace()) from++
            Triple(i + 1, expressionEnd(masked, from), true)
        }
        val lineStart = masked.lastIndexOf('\n', m.range.first) + 1
        val modifiers = masked.substring(lineStart, m.range.first)
        return KotlinFunction(
            name = m.groupValues[1].trim('`'),
            line = masked.substring(0, m.range.first).count { it == '\n' } + 1,
            params = paramNames(masked.substring(open + 1, close)),
            isOverride = "override" in modifiers,
            suppressesUnused = "UNUSED_PARAMETER" in usage.substring(maxOf(0, lineStart - 200), lineStart),
            expressionBody = expression,
            maskedBody = masked.substring(start, end),
            usageBody = usage.substring(start, end)
        )
    }

    /** An expression body ends at the first newline outside brackets that is not a continuation. */
    private fun expressionEnd(text: String, from: Int): Int {
        var depth = 0
        var i = from
        while (i < text.length) {
            when (text[i]) {
                '(', '{', '[' -> depth++
                ')', '}', ']' -> { if (depth == 0) return i; depth-- }
                '\n' -> if (depth == 0) {
                    val next = text.substring(i + 1).trimStart()
                    val prev = text.substring(from, i).trimEnd()
                    val continues = next.startsWith(".") || next.startsWith("?:") || next.startsWith("&&") ||
                        next.startsWith("||") || next.startsWith("else") || prev.endsWith("=") || prev.endsWith("->") ||
                        prev.endsWith("&&") || prev.endsWith("||") || prev.endsWith("+") || prev.endsWith(",")
                    if (!continues) return i
                }
            }
            i++
        }
        return text.length
    }

    private fun matching(text: String, open: Int, o: Char, c: Char): Int? {
        var depth = 0
        for (i in open until text.length) {
            if (text[i] == o) depth++
            if (text[i] == c) { depth--; if (depth == 0) return i }
        }
        return null
    }

    private fun paramNames(list: String): List<String> {
        val parts = mutableListOf<String>()
        var depth = 0
        val cur = StringBuilder()
        for ((k, ch) in list.withIndex()) {
            when {
                ch == '(' || ch == '<' || ch == '[' || ch == '{' -> depth++
                ch == '>' && k > 0 && list[k - 1] == '-' -> Unit
                ch == ')' || ch == '>' || ch == ']' || ch == '}' -> depth--
            }
            if (ch == ',' && depth == 0) { parts += cur.toString(); cur.clear() } else cur.append(ch)
        }
        parts += cur.toString()
        return parts.mapNotNull { p ->
            val head = p.substringBefore(':').trim().split(Regex("\\s+")).lastOrNull()?.removePrefix("@")
            head?.takeIf { it.isNotEmpty() && it.first().isLetter() || it == "_" }
        }.filter { it != "_" }
    }
}

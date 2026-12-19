// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.reality

import atropos.core.verification.sham.KotlinFunctions

/** One `fun` in a test file: its name, whether it is a @Test, its body and whole-declaration spans. */
data class TestSourceFunction(
    val name: String,
    val isTest: Boolean,
    val body: IntRange,
    val declaration: IntRange,
    val firstLine: Int,
    val lastLine: Int
)

/**
 * SD12-AF-05. A Kotlin test file read through two equal-length views: [code] blanks comments and
 * string contents, [usage] blanks comments only. Offsets agree, so spans index both.
 */
class KotlinTestSource(source: String) {
    val code: String
    val usage: String

    init {
        val (masked, withStrings) = KotlinFunctions.mask(source)
        code = masked
        usage = withStrings
    }

    val functions: List<TestSourceFunction> by lazy {
        HEADER.findAll(code).map { m ->
            val paramsEnd = close(m.range.last)
            val body = body(paramsEnd)
            TestSourceFunction(
                name = m.groupValues[1].trim('`'),
                isTest = TEST_ANNOTATION.containsMatchIn(annotations(m.range.first)),
                body = body,
                declaration = m.range.first..body.last,
                firstLine = lineOf(m.range.first),
                lastLine = lineOf(body.last.coerceAtLeast(m.range.first))
            )
        }.toList()
    }

    /** (name, declaration line) of every val/var that sits outside all function bodies. */
    val properties: List<Pair<String, String>> by lazy {
        PROPERTY.findAll(code).filter { p -> functions.none { p.range.first in it.body } }.map { p ->
            val end = code.indexOf('\n', p.range.last).let { if (it < 0) code.length else it }
            p.groupValues[1] to code.substring(p.range.first, end)
        }.toList()
    }

    fun lineOf(offset: Int): Int = code.substring(0, offset.coerceIn(0, code.length)).count { it == '\n' } + 1

    private fun annotations(funAt: Int): String {
        val lineStart = code.lastIndexOf('\n', funAt - 1) + 1
        val parts = mutableListOf(code.substring(lineStart, funAt))
        var k = lineStart - 1
        while (k > 0) {
            val prev = code.lastIndexOf('\n', k - 1) + 1
            val line = code.substring(prev, k).trim()
            if (!line.startsWith("@")) break
            parts += line
            k = prev - 1
        }
        return parts.joinToString(" ")
    }

    private fun close(openAt: Int): Int {
        var depth = 0
        for (k in openAt until code.length) {
            when (code[k]) {
                '{', '(' -> depth++
                '}', ')' -> if (--depth == 0) return k + 1
            }
        }
        return code.length
    }

    private fun body(after: Int): IntRange {
        var k = after
        while (k < code.length && code[k] != '{' && code[k] != '=' && code[k] != '\n') k++
        if (k >= code.length || code[k] == '\n') return k until k
        if (code[k] == '{') return k until close(k)
        var j = k + 1
        var depth = 0
        var seen = false
        while (j < code.length) {
            val c = code[j]
            when (c) {
                '{', '(' -> depth++
                '}', ')' -> depth--
                '\n' -> if (depth == 0 && seen) break
            }
            if (!c.isWhitespace()) seen = true
            j++
        }
        return (k + 1) until j
    }

    private companion object {
        val HEADER = Regex("""\bfun\s+(?:<[^>]*>\s*)?(?:[\w.]+\.)?(`[^`]+`|\w+)\s*\(""")
        val TEST_ANNOTATION = Regex("""@(?:\w+\.)*Test\b""")
        val PROPERTY = Regex("""(?m)^\s*(?:(?:private|internal|protected|lateinit|override|open)\s+)*(?:val|var)\s+(\w+)""")
    }
}

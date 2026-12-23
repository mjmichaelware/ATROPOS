/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.parser

/**
 * From where to where a Kotlin declaration reaches: from its first modifier to the end of its body,
 * its expression or its type. Annotations and comments above it are not part of it.
 */
object DeclarationExtent {
    private const val MODIFIER = "public|private|internal|protected|open|abstract|final|sealed|data|enum|annotation|value|inner|inline|" +
        "noinline|crossinline|companion|override|suspend|operator|infix|tailrec|external|expect|actual|const|lateinit"
    private val HEAD = Regex("""(?:\b(?:$MODIFIER)\s+)*\b(?:class|object|interface|fun|val|var|typealias)\b[^\n(),;{}=]*$""")

    /** A line that ends like this goes on in the next one. */
    private val OPEN_END = Regex("""(?:[=,.:*/%]|(?<!\+)\+|(?<!-)-|->|&&|\|\||\b(?:by|in|is|as|else|where))\s*$""")

    /** A line that starts like this belongs to the one before. */
    private val GOES_ON = Regex("""^\s*(?:\?\.|\.|\?:|=|:|&&|\|\||\{|\b(?:else|by|where|catch|finally)\b|(?:private\s+|internal\s+|protected\s+)?(?:get|set)\b)""")

    /** [nameOffset] is where the declaration's name starts. The end is exclusive. */
    fun of(source: String, nameOffset: Int): IntRange {
        val code = KotlinLexicalMasker.maskNonCode(source)
        val lineStart = code.lastIndexOf('\n', nameOffset - 1) + 1
        val start = HEAD.find(code.substring(lineStart, nameOffset))?.let { lineStart + it.range.first } ?: nameOffset
        val isParameter = enclosing(code, start) == '('
        var depth = 0
        var angles = 0
        var index = nameOffset
        while (index < code.length) {
            when (code[index]) {
                '(', '[', '{' -> depth++
                ')', ']', '}' -> if (--depth < 0) break
                '<' -> angles++
                '>' -> if (code[index - 1] != '-') angles--
                '\n' -> if (depth == 0 && !isParameter && isCode(source, index) && !goesOn(source, code, index)) break
                ',' -> if (depth == 0 && isParameter && angles <= 0) break
                ';' -> if (depth == 0) break
            }
            index++
        }
        return start until endOfCode(source, code, index)
    }

    private fun goesOn(source: String, code: String, newline: Int): Boolean {
        val end = endOfCode(source, code, newline)
        val endsInLiteral = code[end - 1] == ' '
        val before = code.substring(code.lastIndexOf('\n', end - 1) + 1, end)
        val after = code.substring(newline + 1).lineSequence().firstOrNull { it.isNotBlank() } ?: return false
        return !endsInLiteral && OPEN_END.containsMatchIn(before) || GOES_ON.containsMatchIn(after)
    }

    /** Behind the last character before [limit] that is neither blank nor in a comment. */
    private fun endOfCode(source: String, code: String, limit: Int): Int {
        val visible = code.substring(0, limit).trimEnd().length
        val comment = (visible until limit).firstOrNull {
            (source.startsWith("//", it) || source.startsWith("/*", it)) && isCode(source, it)
        }
        return source.substring(0, comment ?: limit).trimEnd().length
    }

    /** Whether something written at [offset] would be code, and not part of a comment or a literal. */
    private fun isCode(source: String, offset: Int): Boolean =
        KotlinLexicalMasker.maskNonCode(source.substring(0, offset) + "x").endsWith("x")

    /** The bracket that is open at [offset], or null at the top of the file. */
    private fun enclosing(code: String, offset: Int): Char? {
        val open = ArrayDeque<Char>()
        for (index in 0 until offset) when (val character = code[index]) {
            '(', '[', '{' -> open.addLast(character)
            ')', ']', '}' -> open.removeLastOrNull()
        }
        return open.lastOrNull()
    }
}

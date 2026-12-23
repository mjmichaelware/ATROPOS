/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.cli

sealed class LexResult {
    data class Success(val tokens: List<String>) : LexResult()
    data class Error(val message: String) : LexResult()
}

object CommandLexer {
    /** One line that [lex] takes apart into exactly these [words] again. The first is a command and stays as it is. */
    fun line(words: List<String>): String =
        (words.take(1) + words.drop(1).map { if (it.isEmpty() || it.any(::isSpecial)) quote(it) else it }).joinToString(" ")

    /** @param ownWordsFollow tells of the words so far whether the rest of the line is one text, taken as it is. */
    fun lex(input: String, ownWordsFollow: (List<String>) -> Boolean = { false }): LexResult {
        val tokens = mutableListOf<String>()
        val token = StringBuilder()
        var quote: Char? = null
        var started = false
        var index = 0

        while (index < input.length) {
            val ch = input[index]
            if (quote != null) {
                when {
                    ch == quote -> quote = null
                    ch == '\\' && quote == '"' -> {
                        index++
                        if (index >= input.length) return LexResult.Error("Trailing escape character")
                        token.append(input[index])
                        started = true
                    }
                    else -> {
                        token.append(ch)
                        started = true
                    }
                }
            } else {
                when {
                    ch.isWhitespace() -> {
                        if (started) {
                            tokens += token.toString()
                            token.clear()
                            started = false
                            if (ownWordsFollow(tokens)) return LexResult.Success(tokens + ownWords(input.substring(index)))
                        }
                    }
                    (ch == '\'' || ch == '"') && (!started || token.isEmpty()) -> {
                        quote = ch
                        started = true
                    }
                    ch == '\\' -> {
                        index++
                        if (index >= input.length) return LexResult.Error("Trailing escape character")
                        token.append(input[index])
                        started = true
                    }
                    else -> {
                        token.append(ch)
                        started = true
                    }
                }
            }
            index++
        }

        if (quote != null) return LexResult.Error("Unterminated quote")
        if (started) tokens += token.toString()
        return LexResult.Success(tokens)
    }

    /** The text as it stands, or what is inside its quotation marks when they enclose all of it. */
    private fun ownWords(rest: String): List<String> {
        val text = rest.trim()
        if (text.isEmpty()) return emptyList()
        val enclosed = text.first() in "\"'" && closing(text) == text.lastIndex
        return if (enclosed) (lex(text) as LexResult.Success).tokens else listOf(text)
    }

    /** Where the quotation that opens [text] ends. */
    private fun closing(text: String): Int {
        var index = 1
        while (index < text.length && text[index] != text[0]) index += if (text[index] == '\\' && text[0] == '"') 2 else 1
        return index
    }

    private fun isSpecial(ch: Char) = ch.isWhitespace() || ch in "\"'\\"

    private fun quote(word: String) = "\"" + word.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}

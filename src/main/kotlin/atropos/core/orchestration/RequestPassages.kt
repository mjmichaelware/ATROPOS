/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.orchestration

import java.text.BreakIterator
import java.util.Locale

/** One sentence, list item or heading of a request, numbered so that a plan can say what it covers. */
data class Passage(val number: Int, val text: String) {
    override fun toString(): String = "[$number] $text"
}

/** Cuts a request of any length into passages. It judges nothing and leaves nothing out. */
object RequestPassages {
    /** Lines that stand on their own even without a blank line before them: lists, headings, table rows, quotes. */
    private val OWN_LINE = Regex("""^\s*(?:[-*•>|#+]|\d+[.)])""")

    fun of(request: String): List<Passage> {
        val blocks = mutableListOf<StringBuilder>()
        var open = false
        request.lines().forEach { line ->
            when {
                line.isBlank() -> open = false
                open && !OWN_LINE.containsMatchIn(line) -> blocks.last().append(' ').append(line.trim())
                else -> {
                    blocks += StringBuilder(line.trim())
                    open = true
                }
            }
        }
        return blocks.flatMap { sentences(it.toString()) }.mapIndexed { index, text -> Passage(index + 1, text) }
    }

    private fun sentences(text: String): List<String> {
        val breaks = BreakIterator.getSentenceInstance(Locale.ROOT).apply { setText(text) }
        val found = mutableListOf<String>()
        var start = breaks.first()
        var end = breaks.next()
        while (end != BreakIterator.DONE) {
            val piece = text.substring(start, end).trim()
            // "1." or "---" says nothing alone, so it stays with what follows it, or with what came before.
            val joins = found.isNotEmpty() && (found.last().none(Char::isLetter) || piece.none(Char::isLetter))
            if (joins) found[found.lastIndex] = "${found.last()} $piece" else if (piece.isNotEmpty()) found += piece
            start = end
            end = breaks.next()
        }
        return found
    }
}

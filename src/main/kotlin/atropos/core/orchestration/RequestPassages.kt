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

    private val NUMBER = Regex("""\d+[.)]""")

    fun of(request: String): List<Passage> {
        val blocks = mutableListOf<StringBuilder>()
        var open = false
        request.lines().forEach { line ->
            when {
                line.isBlank() -> open = false
                open && !OWN_LINE.containsMatchIn(line) -> blocks.last().append(' ').append(line.trim())
                else -> {
                    blocks += StringBuilder(line.trim())
                    // A heading or a ruled line is over at its end; a list item may go on.
                    open = !line.trimStart().startsWith('#') && line.any(Char::isLetter)
                }
            }
        }
        return joined(blocks.flatMap { sentences(it.toString()) }).mapIndexed { index, text -> Passage(index + 1, text) }
    }

    private fun sentences(text: String): List<String> {
        val breaks = BreakIterator.getSentenceInstance(Locale.ROOT).apply { setText(text) }
        val found = mutableListOf<String>()
        var start = breaks.first()
        var end = breaks.next()
        while (end != BreakIterator.DONE) {
            found += text.substring(start, end).trim()
            start = end
            end = breaks.next()
        }
        return found.filter(String::isNotEmpty)
    }

    /** "1." or "---" says nothing alone, so it stays with what follows it, or with what came before. */
    private fun joined(pieces: List<String>): List<String> {
        val found = mutableListOf<String>()
        pieces.forEach { piece ->
            val joins = found.isNotEmpty() && (found.last().none(Char::isLetter) || piece.none(Char::isLetter))
            // "2." after "1. Fast" opens the next item; only a number that closes nothing goes back.
            if (joins && !(NUMBER.matches(piece) && found.last().any(Char::isLetter))) {
                found[found.lastIndex] = "${found.last()} $piece"
            } else {
                found += piece
            }
        }
        return found
    }
}

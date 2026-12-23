/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.cli.input

import atropos.cli.taxonomy.CommandSynonymTrie
import atropos.core.intent.AliasResolver
import atropos.core.intent.CommandConsolidator

/**
 * Which command a typed line names.
 *
 * "design" alone, or "/design a page", is a command. "design a page for my shop" is a sentence, and a
 * sentence is conversation, whatever its first word is also used for.
 */
object CommandWords {
    private val synonyms = CommandSynonymTrie()

    /** The words with the canonical verb in front, if they name one. */
    fun canonical(words: List<String>): List<String> = if (isSentence(words)) words else CommandConsolidator.consolidate(words)

    /** The words, beginning with the command that carries them out. */
    fun command(words: List<String>): List<String> {
        val first = expanded(words.first())
        if (isSentence(words)) return words
        // A name the menu offers means itself. Only other words are looked up as synonyms.
        val offered = CommandCatalog.registry().findCommand(first) != null
        val named = (if (offered) null else synonyms.resolve(first))?.split(" ") ?: listOf(first)
        val alias = AliasResolver.resolve(named.first())
        return (alias?.let { listOf(it.keyword) + named.drop(1) } ?: named) + words.drop(1)
    }

    /** The words of [line] when it is a sentence, where a quotation mark may stay open; null when it is a command. */
    fun ofSentence(line: String): List<String>? = line.split(Regex("\\s+")).filter(String::isNotEmpty).takeIf(::isSentence)

    private fun isSentence(words: List<String>) = words.size > 1 && !expanded(words.first()).startsWith("/")

    private fun expanded(word: String): String = NumberSignMacroEngine().resolveMacro(word) ?: word
}

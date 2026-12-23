package atropos.cli

import atropos.core.verification.charter.Charter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

@Charter(
    id = "CH-own-words-01",
    guards = ["SD12-AF-02"],
    statement = "If a command ends in the person's own words, then those words reach it exactly as they were typed.",
    hit = "Quotation marks, backslashes, apostrophes and line breaks in a request survive, and an argument handed over by a shell stays one argument.",
    miss = "A request loses its quotation marks, is refused for an open one, or is torn into several arguments.",
    reviewBy = "2027-06-23"
)
class CommandLexerTest {
    @Test
    fun apostrophe_inside_plain_word_is_not_an_unterminated_quote() {
        val result = assertIs<LexResult.Success>(CommandLexer.lex("/artifact build today's report"))
        assertEquals(listOf("/artifact", "build", "today's", "report"), result.tokens)
    }

    @Test
    fun quoted_arguments_still_support_single_quotes() {
        val result = assertIs<LexResult.Success>(CommandLexer.lex("/factory run 'notes app'"))
        assertEquals(listOf("/factory", "run", "notes app"), result.tokens)
    }
}

package atropos.cli

import atropos.cli.input.CommandWords
import atropos.cli.input.OwnWords
import atropos.core.verification.charter.Charter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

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

    private fun words(line: String) = assertIs<LexResult.Success>(CommandLexer.lex(line, OwnWords::follow), line).tokens

    @Test
    fun what_follows_a_command_for_text_is_one_text_and_stays_as_it_was_typed() {
        val text = "It's a \"tally\": print \"lines: N\",\n  then 'words | N and C:\\new"
        listOf("/factory run", "/factory plan", "/goal", "/ps", "/project objective shop", "/mcp call notes add", "/Factory RUN").forEach {
            assertEquals(it.split(' ') + text, words("$it  $text\n"))
        }
        assertEquals(listOf("/factory", "run", "notes app"), words("/factory run 'notes app'"))
        assertEquals(listOf("/factory", "run", "'a' or 'b'"), words("/factory run 'a' or 'b'"))
        assertEquals(listOf("/factory", "run"), words("/factory run  "))
        // Elsewhere the words are arguments, and an open quotation mark is a mistake.
        assertEquals(listOf("/cd", "my folder"), words("/cd \"my folder\""))
        assertIs<LexResult.Error>(CommandLexer.lex("/cd \"my folder", OwnWords::follow))
    }

    @Test
    fun arguments_from_a_shell_are_the_same_arguments_afterwards() {
        listOf(
            listOf("factory", "run", "It's a \"tally\"\n/exit\n  C:\\new "),
            listOf("mcp", "call", "tally", "add", "{\"a\": 19, \"b\": \"x y\"}"),
            listOf("cd", "my \"new\" folder"),
            listOf("status")
        ).forEach { arguments -> assertEquals(arguments, words("/" + CommandLexer.line(arguments)).let { listOf(it.first().drop(1)) + it.drop(1) }) }
    }

    @Test
    fun an_open_quotation_mark_is_nothing_unusual_in_a_sentence() {
        assertEquals(listOf("what", "is", "a", "5\"", "\"disk?"), CommandWords.ofSentence("what is a 5\" \"disk?"))
        assertNull(CommandWords.ofSentence("/cd \"my folder"))
    }
}

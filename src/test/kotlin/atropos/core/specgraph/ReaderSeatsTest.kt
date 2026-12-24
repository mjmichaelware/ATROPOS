/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.specgraph

import atropos.core.AIProvider
import atropos.core.ProviderFactory
import atropos.core.orchestration.WaveAnswer
import atropos.core.provider.ProviderCascadeRouter
import atropos.core.provider.ProviderCircuitBreaker
import atropos.core.verification.charter.Charter
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals

@Charter(
    id = "CH-reader-seats-01",
    guards = ["SD12-AF-02"],
    statement = "If somebody checks a reading, then it is somebody other than the reader whenever anybody else can answer.",
    hit = "The witness is another provider, the question arrives word for word, and only when nobody else answers the same one checks.",
    miss = "A provider confirms its own reading while another one was free.",
    reviewBy = "2027-06-23"
)
class ReaderSeatsTest {

    private val heard = mutableListOf<Pair<String, String>>()

    /** A provider that failed is passed over from then on, in every test of this program. */
    @BeforeTest
    @AfterTest
    fun everybodyIsWell() = ProviderCircuitBreaker.reset()

    private fun seats(answers: (String) -> Boolean) = ProviderReaderSeats(
        cascade = {
            ProviderCascadeRouter(
                factory = ProviderFactory(),
                localHealth = { false },
                localOnly = { false },
                providerResolver = { id ->
                    object : AIProvider {
                        override val name: String = id
                        override fun complete(prompt: String, context: String): String {
                            heard += id to prompt
                            return if (answers(id)) "said by $id" else error("$id is not available")
                        }
                    }
                }
            )
        },
        preferred = { "groq" }
    )

    private fun ask(seats: ProviderReaderSeats, notBy: Set<String>, prompt: String = "what does this ask for?") =
        assertIs<WaveAnswer.Text>(seats.ask("witness", prompt, notBy))

    @Test
    fun `the witness is somebody else as long as anybody else answers`() {
        val everybody = seats { true }
        val reader = ask(everybody, emptySet()).author
        assertNotEquals(reader.lowercase(), ask(everybody, setOf(reader)).author.lowercase())
    }

    @Test
    fun `when nobody else answers the same one is asked and named`() {
        val reader = ask(seats { true }, emptySet()).author
        assertEquals(reader, ask(seats { it.equals(reader, ignoreCase = true) }, setOf(reader)).author)
    }

    @Test
    fun `the question arrives word for word`() {
        val prompt = "Line one\n\n  Password: at least eight characters\t¦ \\n stays \"so\""
        ask(seats { true }, emptySet(), prompt)
        assertEquals(prompt, heard.single().second)
    }

    @Test
    fun `nobody at all is no answer`() {
        assertIs<WaveAnswer.Unavailable>(seats { false }.ask("reader", "anything", emptySet()))
    }
}

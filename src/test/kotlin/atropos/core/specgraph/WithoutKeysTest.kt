/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.specgraph

import atropos.core.verification.charter.Charter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-without-keys-01",
    guards = ["SD12-AF-02"],
    statement = "If a text holds a real key, then no model sees the key, and a text that only speaks of keys and passwords is shown whole.",
    hit = "The line with the key is covered and all others are unchanged.",
    miss = "A key leaves the machine, or a sentence about passwords is blacked out and cannot be understood.",
    reviewBy = "2027-06-23"
)
class WithoutKeysTest {

    private val key = "ghp_" + "a1B2c3D4".repeat(5).take(36)

    @Test
    fun `a text that only speaks of keys is shown whole`() {
        val text = "Password: at least eight characters.\nThe API key must never be printed.\ntoken = the word a visitor types\n"
        assertEquals(text, WithoutKeys.shown(text))
    }

    @Test
    fun `only the line that holds a key is covered`() {
        val shown = WithoutKeys.shown("The shop must open at nine.\nuse $key for it\nThe till must print a receipt.")
        assertFalse(key in shown)
        val lines = shown.lines()
        assertEquals(3, lines.size)
        assertEquals("The shop must open at nine.", lines.first())
        assertEquals("The till must print a receipt.", lines.last())
        assertTrue(lines[1].isNotBlank())
    }
}

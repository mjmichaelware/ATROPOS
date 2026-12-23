/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.provider

import atropos.core.verification.charter.Charter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-critique-01",
    guards = ["SD12-AF-02"],
    statement = "If a patch is approved, then a connected reviewer other than its author approved it.",
    hit = "A reviewer's yes approves; counting lines can only refuse.",
    miss = "A patch is approved because it is short, because nobody answered, or by the provider that wrote it.",
    reviewBy = "2027-06-23"
)
class CrossProviderCritiqueEngineTest {
    private val small = "--- a/A.kt\n+++ b/A.kt\n@@ -1 +1 @@\n-return x > 0\n+return x >= 0\n"
    private val asked = mutableListOf<String>()

    private fun engine(answer: ReviewAnswer?) = CrossProviderCritiqueEngine(
        PatchReviewer { _, provider -> asked += provider; answer }
    )

    private fun audit(engine: CrossProviderCritiqueEngine, diff: String, auditor: String = "reviewer") =
        engine.dispatchAudit(engine.prepareDensePacket("issue-1", mapOf("A.kt" to "return x > 0\n"), diff), auditor, "author")

    @Test
    fun the_reviewers_answer_decides() {
        assertTrue(audit(engine(ReviewAnswer(true, "right")), small).approved)
        assertFalse(audit(engine(ReviewAnswer(false, "wrong boundary")), small).approved)
        assertEquals(listOf("reviewer", "reviewer"), asked)
    }

    @Test
    fun nobody_connected_no_answer_and_the_author_itself_do_not_approve() {
        assertFalse(audit(CrossProviderCritiqueEngine(), small).approved)
        assertFalse(audit(engine(null), small).approved)
        assertFalse(audit(engine(ReviewAnswer(true, "mine")), small, auditor = "author").approved)
        assertEquals(listOf("reviewer"), asked, "the author must not even be asked")
    }

    @Test
    fun a_patch_that_is_all_comments_or_empty_is_refused_without_asking() {
        val comments = "@@ -1,0 +1,20 @@\n" + (1..20).joinToString("\n") { "+// note $it" }
        val engine = engine(ReviewAnswer(true, "fine"))

        assertTrue(audit(engine, comments).cosmeticOverEdit)
        assertFalse(audit(engine, comments).approved)
        assertFalse(audit(engine, "").approved)
        assertEquals(emptyList(), asked)
    }

    @Test
    fun only_added_lines_lose_their_trailing_blanks() {
        val diff = "--- a/A.kt\n+++ b/A.kt\n@@ -1,3 +1,3 @@\n keep  \n \n-old  \n+new  \n"

        assertEquals(diff.replace("+new  ", "+new"), CrossProviderCritiqueEngine().filterStrictMinimalPatch(diff))
    }
}

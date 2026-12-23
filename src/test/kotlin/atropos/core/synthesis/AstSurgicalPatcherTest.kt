/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.synthesis

import atropos.core.parser.TreeSitterGrammarBridge
import atropos.core.verification.charter.Charter
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@Charter(
    id = "CH-surgical-patch-01",
    guards = ["SD12-AF-02"],
    statement = "If one declaration of a file is replaced, then every other character of that file stays as it was.",
    hit = "A function in the middle of a class is exchanged, and what stands before and after it is untouched.",
    miss = "The rest of the file is lost, the wrong one of two equal names is replaced, or a name that is not there is accepted.",
    reviewBy = "2027-06-23"
)
class AstSurgicalPatcherTest {
    private val file = """
        |package shop
        |
        |import java.time.Instant
        |
        |/** What is sold. */
        |data class Item(val name: String, val prices: Map<String, Int> = mapOf("a" to 1), val note: String?)
        |
        |class Till(private val items: List<Item>) {
        |    val names: List<String>
        |        get() = items.map { it.name } // fun total() = 0
        |
        |    /** The sum. */
        |    @Suppress("unused")
        |    internal fun total(): Int =
        |        items
        |            .sumOf { item -> item.prices.values.sum() }
        |
        |    fun text() = "fun total() = {"
        |
        |    fun close(at: Instant): String {
        |        if (items.isEmpty()) {
        |            return "}"
        |        }
        |        return at.toString()
        |    }
        |}
        |
        |object Other { fun close() = 1 }
        |""".trimMargin()

    private fun splice(scope: String, replacement: String) = AstSurgicalPatcher().spliceNode(TreeSitterGrammarBridge().parseTree(file), scope, replacement)

    private fun refusal(scope: String, replacement: String) = assertFailsWith<IllegalArgumentException> { splice(scope, replacement) }.message.orEmpty()

    @Test
    fun only_the_named_declaration_changes() {
        val total = "internal fun total(): Int =\n        items\n            .sumOf { item -> item.prices.values.sum() }"
        val close = file.substring(file.indexOf("fun close(at"), file.indexOf("\n}\n\nobject"))
        mapOf(
            "total" to (total to "fun total(): Int {\n        return 7\n    }"),
            "Till.close" to (close to "fun close(at: Instant) = \"\""),
            "text" to ("fun text() = \"fun total() = {\"" to "fun text() = \"\""),
            "names" to ("val names: List<String>\n        get() = items.map { it.name }" to "val names = emptyList<String>()"),
            "prices" to ("val prices: Map<String, Int> = mapOf(\"a\" to 1)" to "val prices: Map<String, Int>"),
            "note" to ("val note: String?" to "val note: String"),
            "Other" to ("object Other { fun close() = 1 }" to "object Other"),
            "Other.close" to ("fun close() = 1" to "fun close() = 2")
        ).forEach { (scope, change) ->
            val (now, then) = change
            assertEquals(2, file.split(now).size, "$scope is there once")
            assertEquals(file.replace(now, then), splice(scope, "```kotlin\n$then\n```"), scope)
        }
    }

    @Test
    fun what_is_not_exactly_that_declaration_is_refused() {
        assertContains(refusal("sum", "fun sum() = 1"), "not declared here")
        assertContains(refusal("close", "fun close() = 1"), "declared 2 times")
        assertContains(refusal("total", "// done"), "declares nothing")
        assertContains(refusal("total", "fun sum() = 1"), "does not declare 'total'")
        assertContains(refusal("total", file), "a whole file was sent")
        assertContains(refusal("total", "fun total() = 1\n\nfun more() = 2"), "more was sent")
        assertContains(refusal("total", "fun total() = (1"), "would be broken")
    }
}

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.dag

import atropos.core.verification.charter.Charter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-order-01",
    guards = ["SD12-AF-02"],
    statement = "If needs are turned into an order, then as many as possible are kept and nothing ends up waiting for itself.",
    hit = "Only the need that would close a circle is left out, whichever way the text put them.",
    miss = "A circle remains, or needs are dropped only because the text names them in another order.",
    reviewBy = "2027-06-23"
)
class OrderWithoutCirclesTest {

    @Test
    fun `needs are kept whichever way the text puts them`() {
        assertEquals(listOf(listOf(2), emptyList(), listOf(1)), OrderWithoutCircles.among(listOf("a", "b", "c"), listOf(listOf("c"), emptyList(), listOf("b"))))
    }

    @Test
    fun `only the need that closes a circle is left out, and the one that points back stays`() {
        assertEquals(listOf(emptyList(), listOf(0)), OrderWithoutCircles.among(listOf("a", "b"), listOf(listOf("b"), listOf("a"))))
        val ring = OrderWithoutCircles.among(listOf("a", "b", "c"), listOf(listOf("c"), listOf("a"), listOf("b")))
        assertEquals(listOf(emptyList(), listOf(0), listOf(1)), ring)
    }

    @Test
    fun `nothing waits for itself or for something nobody has`() {
        assertEquals(listOf(emptyList<Int>()), OrderWithoutCircles.among(listOf("a"), listOf(listOf("a", "unknown"))))
        val order = OrderWithoutCircles(3)
        assertTrue(order.add(1, 0))
        assertTrue(order.add(2, 1))
        assertFalse(order.add(0, 2))
        assertFalse(order.add(1, 1))
        assertEquals(emptySet(), order.before(0))
    }

    @Test
    fun `of two things with one name the first is meant`() {
        assertEquals(listOf(emptyList(), emptyList(), listOf(0)), OrderWithoutCircles.among(listOf("a", "a", "b"), listOf(emptyList(), emptyList(), listOf("a"))))
    }
}

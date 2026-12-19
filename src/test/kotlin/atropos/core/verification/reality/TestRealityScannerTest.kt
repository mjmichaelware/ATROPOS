package atropos.core.verification.reality

import atropos.core.verification.charter.Charter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@Charter(
    id = "CH-test-reality-01",
    guards = ["SD12-AF-05"],
    statement = "If a test counts toward coverage, then it must assert something, its assertions must be able to fail, and once mocks and hand-written fakes are set aside it must still reach a real production symbol.",
    hit = "An assertion-free test, an assertTrue(true), an assertEquals(x, x) and a test of its own constants are each reported; a determinism check, a helper that asserts and a property built from production code are not.",
    miss = "A planted fake test goes unreported, or an honest test is reported because its assertion sits in a helper or its production object sits in a property.",
    reviewBy = "2027-06-19"
)
class TestRealityScannerTest {
    private val prod = "package atropos.demo\n\nclass Adder { fun add(a: Int, b: Int) = a + b }\n"
    private val index = ProductionSymbolIndex(mapOf("atropos.demo" to ProductionSymbolIndex.declaredNames(prod)))

    private fun scan(body: String): List<RealityFinding> {
        val source = "package atropos.demo\n\nimport kotlin.test.Test\nimport kotlin.test.assertEquals\n\nclass AdderTest {\n$body\n}\n"
        return TestRealityScanner.scan(source, index.namesInScope(source))
    }

    private fun defects(body: String) = scan(body).map { it.defect }.toSet()

    @Test
    fun `the index sees the production class`() {
        assertEquals(setOf("Adder"), ProductionSymbolIndex.declaredNames(prod))
    }

    @Test
    fun `a test with no assertion is reported`() {
        assertEquals(setOf(RealityDefect.ASSERTION_FREE), defects("@Test fun adds() {\n Adder().add(1, 2)\n}"))
    }

    @Test
    fun `assertions that cannot fail are reported`() {
        listOf("assertTrue(true)", "assertEquals(x, x)", "assertEquals(\"a\", \"a\")").forEach { line ->
            val found = defects("@Test fun adds() {\n val x = Adder().add(1, 2)\n $line\n}")
            assertTrue(RealityDefect.TAUTOLOGICAL in found, "$line gave $found")
        }
    }

    @Test
    fun `a determinism check and differing strings are honest`() {
        assertEquals(emptySet(), defects("@Test fun same() {\n assertEquals(Adder().add(1, 2), Adder().add(1, 2))\n}"))
        assertEquals(emptySet(), defects("@Test fun differ() {\n assertEquals(\"a\", \"b\" + Adder().add(0, 0))\n}"))
    }

    @Test
    fun `a test of its own constants or of a fake is reported`() {
        assertEquals(setOf(RealityDefect.MOCK_ONLY),
            defects("private val ids = listOf(\"home\")\n@Test fun spine() {\n assertEquals(true, ids.contains(\"home\"))\n}"))
        assertEquals(setOf(RealityDefect.MOCK_ONLY),
            defects("private class FakeAdder { fun add(a: Int, b: Int) = 3 }\n@Test fun adds() {\n assertEquals(3, FakeAdder().add(1, 2))\n}"))
    }

    @Test
    fun `assertions in helpers and production held in properties count`() {
        assertEquals(emptySet(),
            defects("private fun expectSum(n: Int) = assertEquals(3, n)\n@Test fun adds() {\n expectSum(Adder().add(1, 2))\n}"))
        assertEquals(emptySet(), defects("private val adder = Adder()\n@Test fun adds() {\n assertEquals(3, adder.add(1, 2))\n}"))
    }

    @Test
    fun `with no production index the reality check is skipped, not guessed`() {
        val source = "class GenTest {\n@Test fun t() {\n assertEquals(3, 1 + 2)\n}\n}\n"
        assertEquals(emptyList(), TestRealityScanner.scan(source, emptySet()))
    }
}

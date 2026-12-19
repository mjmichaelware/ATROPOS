package atropos.core.verification.sham

import atropos.core.verification.charter.Charter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-sham-detector-01",
    guards = ["SD12-AF-02"],
    statement = "If a function takes inputs, then it must read them and its answer must be able to change with them; a function that ignores a parameter, returns a constant, gives one value on every branch or overrides a contract with nothing must be reported, and a probed function must show the relation its charter names.",
    hit = "The planted shams are each reported with their pattern, the honest functions beside them are not, a constant function fails its probe and a monotone one passes.",
    miss = "A sham goes unreported, an honest function that uses its parameter only in a string template is reported, or a constant function passes its probe.",
    reviewBy = "2027-06-19"
)
class ShamDetectorTest {
    private val source = """
        package demo

        interface Check { fun run(input: String): Boolean }

        class Shams : Check {
            fun ignores(script: String, patch: String): Boolean = patch.isNotBlank()
            fun constant(x: Int): Int = 42
            fun fixedList(query: String): List<String> {
                return emptyList()
            }
            fun branches(flag: Boolean): String = if (flag) "ok" else "ok"
            override fun run(input: String): Boolean {}
        }

        class Honest {
            fun greet(name: String): String = "hi ${'$'}name"
            fun total(values: List<Int>): Int =
                values.sum()
            fun pick(a: Int, transform: (Int) -> Int): Int = transform(a)
            fun ignoredOnPurpose(@Suppress("UNUSED_PARAMETER") x: Int): Int = 1
        }
    """.trimIndent()

    @Test
    fun plantedShamsAreReportedAndHonestFunctionsAreNot() {
        val found = ShamPatternScanner.scan(source).map { it.function to it.pattern }.toSet()
        assertTrue(("ignores" to ShamPattern.UNUSED_PARAMETER) in found, found.toString())
        assertTrue(("constant" to ShamPattern.LITERAL_RETURN) in found, found.toString())
        assertTrue(("fixedList" to ShamPattern.LITERAL_RETURN) in found, found.toString())
        assertTrue(("branches" to ShamPattern.SAME_VALUE_BRANCHES) in found, found.toString())
        assertTrue(("run" to ShamPattern.EMPTY_OVERRIDE) in found, found.toString())
        val honest = setOf("greet", "total", "pick")
        assertEquals(emptySet(), found.filter { it.first in honest }.toSet())
    }

    @Test
    fun probeFailsAConstantAndPassesAMonotoneFunction() {
        val probe = ShamPropertyProbe()
        assertFalse(probe.probeNumber(ChartedRelation.DEPENDS_ON_INPUT) { 7.0 }.passed)
        assertFalse(probe.probeNumber(ChartedRelation.NON_DECREASING, 0L..100L) { n -> -n.toDouble() }.passed)
        assertTrue(probe.probeNumber(ChartedRelation.NON_DECREASING, 0L..100L) { n -> n * 2.0 }.passed)
        assertFalse(probe.probeText { 1 }.passed)
    }

    @Test
    fun catalogDrillPassesOnTheRealEngineFunctions() {
        val failed = ShamProbeCatalog.run().filter { !it.second.passed }.map { "${it.first.id}: ${it.second.counterexample}" }
        assertEquals(emptyList(), failed)
    }
}

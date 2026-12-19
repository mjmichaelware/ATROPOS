package atropos.core.verification

import atropos.core.verification.charter.ChartedTest
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@Charter(
    id = "CH-check-quality-01",
    guards = ["SD12-TT-07"],
    statement = "If a check is measured, then its sensitivity must count only compiling mutants it rejects, its specificity must count correct rewrites it accepts, and it may judge code only when both reach 90 percent.",
    hit = "Charter-targeted mutants touch only the charter's subject lines, correct variants preserve behaviour, non-compiling mutants are excluded, and the 90 percent bar is enforced on both scores.",
    miss = "A non-compiling mutant counts as caught, a mutant changes a line outside the subject, or a check below 90 percent on either score may judge.",
    reviewBy = "2027-06-19"
)
class CheckQualityTest {
    private val source = """
        import b.B
        import a.A

        fun isAdult(age: Int): Boolean {
            return age >= 18
        }

        fun label(n: Int): String = if (n == 0) "none" else "some"
    """.trimIndent()

    private val charter = ChartedTest("T.kt", "T", "CH-t", listOf("SD12-TT-07"),
        "If `isAdult` is asked about an age, then 18 and over must be adult.", "adult from 18", "17 counted as adult", "")

    private val engine = MutationInjectionEngine()

    @Test
    fun `charter targeted mutants touch only the charter's subject`() {
        val mutants = engine.charterTargeted(source, charter)
        assertTrue(mutants.isNotEmpty())
        for (m in mutants) {
            val changed = source.lines().indices.filter { source.lines()[it] != m.source.lines()[it] }
            assertEquals(1, changed.size)
            assertTrue(source.lines()[changed.single()].contains("isAdult") || source.lines()[changed.single()].contains("age"),
                "mutated outside the subject: ${m.description}")
        }
        assertTrue(mutants.none { "label" in it.source.lines()[it.line - 1] && it.source.lines()[it.line - 1] != source.lines()[it.line - 1] })
    }

    @Test
    fun `correct variants differ from the source`() {
        val variants = engine.correctVariants(source)
        assertTrue(variants.any { it.description == "imports reordered" })
        assertTrue(variants.any { "(age >= 18)" in it.source })
        assertTrue(variants.all { it.source != source })
    }

    @Test
    fun `non compiling mutants are excluded, not counted as caught`() {
        val oracle = MutationTestingOracle()
        val mutants = listOf(Mutant("a", 1, "x"), Mutant("b", 1, "y"), Mutant("c", 1, "z"))
        val outcomes = mapOf("x" to CheckOutcome.REJECTED, "y" to CheckOutcome.DID_NOT_COMPILE, "z" to CheckOutcome.ACCEPTED)
        assertEquals(0.5, oracle.scoreSensitivity(mutants) { outcomes.getValue(it) })
        assertNull(oracle.scoreSensitivity(listOf(Mutant("b", 1, "y"))) { outcomes.getValue(it) })
    }

    @Test
    fun `a check may judge only when both scores reach ninety percent`() {
        assertTrue(CheckQuality("c", 0.95, 0.9).mayJudge)
        assertFalse(CheckQuality("c", 0.95, 0.89).mayJudge)
        assertFalse(CheckQuality("c", 0.89, 1.0).mayJudge)
        assertFalse(CheckQuality("c", null, 1.0).mayJudge)
    }

    @Test
    fun `a check that rejects behaviour preserving rewrites has low specificity`() {
        val oracle = MutationTestingOracle()
        val variants = engine.correctVariants(source)
        val formSensitive = oracle.scoreSpecificity(variants) { if (it == source) CheckOutcome.ACCEPTED else CheckOutcome.REJECTED }
        assertEquals(0.0, formSensitive)
        val behavioural = oracle.scoreSpecificity(variants) { CheckOutcome.ACCEPTED }
        assertEquals(1.0, behavioural)
    }

    @Test
    fun `defect memory survives a restart and is idempotent`() {
        val root = Files.createTempDirectory("defects")
        val first = DefectMemory(root).remember("src/A.kt", "off by one", "return age > 18")
        val second = DefectMemory(root).remember("src/A.kt", "off by one", "return age > 18")
        assertEquals(first, second)
        val recalled = DefectMemory(root).recall("src/A.kt")
        assertEquals(listOf("return age > 18"), recalled.map { it.source })
        assertEquals("off by one", recalled.single().description)
    }
}

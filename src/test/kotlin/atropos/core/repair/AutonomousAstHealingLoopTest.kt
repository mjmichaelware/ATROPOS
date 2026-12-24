/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.repair

import atropos.core.verification.charter.Charter
import atropos.core.AIProvider
import atropos.core.ProviderFactory
import atropos.core.factory.ProjectLanguage
import atropos.core.provider.ProviderCascadeRouter
import atropos.core.provider.ProviderCircuitBreaker
import java.nio.file.Path
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-healing-loop-01",
    guards = ["SD12-AF-02", "SD12-AF-07"],
    statement = "If a compile error is reported as healed, then the check that found it was run again on the new code and no longer finds it.",
    hit = "A repair that still fails is tried again with what is still wrong, and stays unhealed when the tries are used up.",
    miss = "An error counts as healed because an answer arrived, or because a comment says so.",
    reviewBy = "2027-06-23"
)
class AutonomousAstHealingLoopTest {

    /** A provider that failed in another test of this program is passed over in this one as well. */
    @BeforeTest
    fun everybodyIsWell() = ProviderCircuitBreaker.reset()

    @Test
    fun `every error in a compiler log is found with its place`() {
        val loop = AutonomousAstHealingLoop(Path.of("."))

        val rawLog = """
            > Task :compileKotlin FAILED
            e: file:///root/ATROPOS/src/Main.kt:15:20 Unresolved reference: foo
            e: file:///root/ATROPOS/src/Utils.kt:32:5 Type mismatch: inferred type is String but Int was expected
        """.trimIndent()

        val slices = loop.sliceCompilerLog(rawLog)
        assertEquals(2, slices.size)
        assertEquals(15, slices[0].line)
        assertEquals(20, slices[0].column)
        assertTrue(slices[0].message.contains("Unresolved reference: foo"))
    }

    /** Answers with [answers] in turn, and with the last of them from then on. */
    private fun heal(vararg answers: String): HealingAttemptResult = AutonomousAstHealingLoop(Path.of(".")).healWithGracefulFailover(
        slice = DiagnosticSlice("Main.kt", 1, 9, "KOTLIN_COMPILE_ERR", "Unresolved reference: foo", ""),
        currentCode = "val a = foo",
        language = ProjectLanguage.KOTLIN,
        cascadeRouter = ProviderCascadeRouter(factory = ProviderFactory(), providerResolver = { provider ->
            object : AIProvider {
                override val name = provider
                override fun complete(prompt: String, context: String): String {
                    asked += prompt
                    return answers[minOf(asked.size, answers.size) - 1]
                }
            }
        }),
        initialProvider = "groq",
        check = { code ->
            listOf("foo", "bar").filter { it in code }.map { DiagnosticSlice("Main.kt", 1, 9, "KOTLIN_COMPILE_ERR", "Unresolved reference: $it", "") }
        }
    )

    private val asked = mutableListOf<String>()

    @Test
    fun `an error is healed when the check no longer finds it`() {
        val healed = heal("val a = bar", "val a = 1")
        assertTrue(healed.diagnosticResolved)
        assertEquals(2, healed.attemptNumber)
        assertEquals("val a = 1", healed.repairedDiff)
        assertContains(asked[1], "Unresolved reference: bar")
        assertContains(asked[1], "val a = bar")
    }

    @Test
    fun `an answer alone heals nothing`() {
        val result = heal("val a = foo // [HEALED] resolved: foo")
        assertFalse(result.diagnosticResolved)
        assertEquals(listOf("Unresolved reference: foo"), result.remainingErrors.map { it.message })
        assertEquals(3, asked.size)
    }
}

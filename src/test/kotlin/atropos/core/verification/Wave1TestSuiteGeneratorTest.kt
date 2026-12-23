/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.verification

import atropos.core.contract.ContractLattice
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-generated-tests-01",
    guards = ["SD12-AF-05"],
    statement = "If generated tests are reported as proven, then they reach the code they are about and were seen to fail on empty stubs.",
    hit = "A written test that fails on stubs is kept; without an author, without a run, or when it passes on stubs, nothing is proven.",
    miss = "Tests about their own stand-in or about nothing are written to disk and reported as failing on stubs.",
    reviewBy = "2027-06-23"
)
class Wave1TestSuiteGeneratorTest {
    private val worktree = Files.createTempDirectory("atropos-wave1-")
    private val lattice = ContractLattice(
        latticeId = "lattice-1",
        interfaceFiles = mapOf("interfaces/ILedger.kt" to "package atropos.generated.contracts\ninterface ILedger { fun total(): Int }\n"),
        schemas = emptyMap()
    )
    private val good = """
        package atropos.generated
        import atropos.generated.contracts.ILedger
        import kotlin.test.Test
        import kotlin.test.assertEquals
        class ILedgerWave1Test {
            @Test
            fun an_empty_ledger_totals_zero() {
                val ledger: ILedger = open()
                assertEquals(0, ledger.total())
            }
        }
    """.trimIndent()
    private val written = worktree.resolve("src/test/kotlin/atropos/generated/ILedgerWave1Test.kt")

    @Test
    fun a_test_that_fails_on_stubs_is_kept_and_proven() {
        val suite = Wave1TestSuiteGenerator(GeneratedTestAuthor { good }, StubTestRunner { _, _ -> StubOutcome.FAILED }).generate(lattice, worktree)

        assertTrue(suite.verifiedFailsOnStub, "$suite")
        assertEquals(good, Files.readString(written))
    }

    @Test
    fun without_an_author_nothing_is_written_or_proven() {
        val suite = Wave1TestSuiteGenerator().generate(lattice, worktree)

        assertFalse(suite.verifiedFailsOnStub)
        assertEquals(StubOutcome.NOT_RUN, suite.stubOutcome)
        assertEquals(listOf("ILedger: no test was written"), suite.refused)
        assertTrue(Files.notExists(worktree.resolve("src")))
    }

    @Test
    fun tests_that_were_not_run_or_that_pass_on_stubs_prove_nothing() {
        val notRun = Wave1TestSuiteGenerator(GeneratedTestAuthor { good }).generate(lattice, worktree)
        assertFalse(notRun.verifiedFailsOnStub)
        assertTrue(Files.exists(written))

        val passed = Wave1TestSuiteGenerator(GeneratedTestAuthor { good }, StubTestRunner { _, _ -> StubOutcome.PASSED }).generate(lattice, worktree)
        assertFalse(passed.verifiedFailsOnStub)
        assertTrue(passed.testFiles.isEmpty())
        assertTrue(Files.notExists(written))
    }

    @Test
    fun the_tests_this_generator_used_to_write_are_refused() {
        val standIn = good.replace("val ledger: ILedger = open()", "val ledger = object : ILedger { override fun total() = 0 }")
        val aboutNothing = good.replace("val ledger: ILedger = open()", "val sample = 5").replace("0, ledger.total()", "sample, sample")

        for (fake in listOf(standIn, aboutNothing, "class ILedgerWave1Test")) {
            val suite = Wave1TestSuiteGenerator(GeneratedTestAuthor { fake }, StubTestRunner { _, _ -> StubOutcome.FAILED }).generate(lattice, worktree)

            assertTrue(suite.testFiles.isEmpty() && suite.refused.isNotEmpty(), "accepted:\n$fake")
            assertTrue(Files.notExists(written))
        }
    }

    @Test
    fun boundary_tests_are_only_written_for_code_that_branches() {
        val sources = Files.createDirectories(worktree.resolve("src/main/kotlin/app"))
        Files.writeString(sources.resolve("Limit.kt"), "package app\nfun capped(value: Int) = if (value > 10) 10 else value\n")
        Files.writeString(sources.resolve("Name.kt"), "package app\nfun shout(name: String) = name.uppercase()\n")
        val asked = mutableListOf<String>()
        val author = GeneratedTestAuthor { request ->
            asked += request.target
            "package app\nimport kotlin.test.Test\nimport kotlin.test.assertEquals\nclass ${request.testClass} {\n" +
                "    @Test\n    fun eleven_is_capped() {\n        assertEquals(10, capped(11))\n    }\n}\n"
        }

        val files = ConcolicTestGenerator(author).generateCoverageTests(worktree)

        assertEquals(listOf("Limit"), asked)
        assertEquals(listOf(worktree.resolve("src/test/kotlin/app/LimitBoundaryTest.kt")), files)
        assertTrue(ConcolicTestGenerator().generateCoverageTests(worktree).isEmpty())
    }
}

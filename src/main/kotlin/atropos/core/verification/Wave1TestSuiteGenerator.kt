/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.verification

import atropos.core.contract.ContractLattice
import java.nio.file.Files
import java.nio.file.Path

enum class StubOutcome { FAILED, PASSED, NOT_RUN }

/** Runs the written tests against empty stubs of the code they are about. A compile error is not FAILED. */
fun interface StubTestRunner {
    fun run(worktree: Path, testFiles: Set<String>): StubOutcome
}

data class GeneratedTestSuite(
    val testFiles: Map<String, String>,
    val stubOutcome: StubOutcome,
    /** Why a test is missing: nobody wrote it, or what was written was refused. */
    val refused: List<String> = emptyList(),
    val prngSeeds: List<Long> = emptyList()
) {
    /** Only tests that were seen to fail on empty stubs say anything when they pass later. */
    val verifiedFailsOnStub: Boolean get() = testFiles.isNotEmpty() && stubOutcome == StubOutcome.FAILED
}

/**
 * The tests of a contract, written before the code that has to meet it (SD7-T3-010).
 *
 * The [author] writes them and the [stubRunner] shows that they fail on empty stubs. With either one
 * not connected the suite says so; it never claims tests that were not written or not run.
 */
class Wave1TestSuiteGenerator(
    private val author: GeneratedTestAuthor? = null,
    private val stubRunner: StubTestRunner? = null,
    private val boundaryTests: ConcolicTestGenerator = ConcolicTestGenerator(author)
) {
    fun generate(lattice: ContractLattice, worktree: Path): GeneratedTestSuite {
        val accepted = linkedMapOf<String, String>()
        val refused = mutableListOf<String>()

        for ((interfacePath, contract) in lattice.interfaceFiles) {
            val name = interfacePath.substringAfterLast("/").removeSuffix(".kt")
            val testClass = "${name}Wave1Test"
            val test = author?.write(GeneratedTestRequest(name, testClass, PACKAGE, contract, FOCUS))
            val problems = when {
                test.isNullOrBlank() -> listOf("no test was written")
                else -> GeneratedTestScreen.refusals(test, name, setOf(name))
            }
            if (test == null || problems.isNotEmpty()) {
                refused += problems.map { "$name: $it" }
            } else {
                accepted["src/test/kotlin/atropos/generated/$testClass.kt"] = test
            }
        }

        accepted.forEach { (path, test) ->
            val file = worktree.resolve(path)
            Files.createDirectories(file.parent)
            Files.writeString(file, test)
        }
        boundaryTests.generateCoverageTests(worktree).forEach { file ->
            accepted[worktree.relativize(file).toString()] = Files.readString(file)
        }

        val outcome = if (accepted.isEmpty()) StubOutcome.NOT_RUN else stubRunner?.run(worktree, accepted.keys) ?: StubOutcome.NOT_RUN
        if (outcome == StubOutcome.PASSED) {
            accepted.keys.forEach { Files.deleteIfExists(worktree.resolve(it)) }
            return GeneratedTestSuite(emptyMap(), outcome, refused + "the tests pass on empty stubs, so they check nothing", SEEDS)
        }
        return GeneratedTestSuite(accepted, outcome, refused, SEEDS)
    }

    private companion object {
        const val PACKAGE = "atropos.generated"
        const val SEED = 0x5D7_F002_0026L
        val SEEDS = listOf(SEED)
        const val FOCUS = "What the contract promises, for ordinary input, for the smallest, largest, empty and zero " +
            "values of each type, and for random input drawn from java.util.Random with the seed $SEED."
    }
}

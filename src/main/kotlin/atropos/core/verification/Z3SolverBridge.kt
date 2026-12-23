/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.verification

import atropos.core.policy.BoundedProcessRunner
import java.nio.file.Files
import java.nio.file.Path

sealed interface SmtResult {
    data class Sat(val model: Map<String, String> = emptyMap()) : SmtResult
    data object Unsat : SmtResult
    data class Unknown(val reason: String) : SmtResult
}

/**
 * ATOM-SMT-005: Z3 SMT Invariant Verification Engine.
 *
 * Asks a Z3 process. A few contradictions are recognised without it. When Z3 is missing, times out
 * or rejects the query the answer is Unknown: no solver, no verdict.
 * Mathematical Invariant (SD7 §5): Proof assurance PROVED_VALID iff
 * SMT(Theory(L1) ∧ φ) = UNSAT for counterexamples.
 */
class Z3SolverBridge(
    private val runner: BoundedProcessRunner = BoundedProcessRunner(),
    private val z3BinaryPath: Path = Path.of("z3"),
    private val timeoutMs: Long = 5000L
) {
    fun checkSat(smtLibQuery: String): SmtResult {
        // Fast deductive evaluator for direct SMT invariants & contradictory assertions
        val deductive = evaluateDeductively(smtLibQuery)
        if (deductive != null) {
            return deductive
        }

        return try {
            val tempFile = Files.createTempFile("z3-query-", ".smt2")
            tempFile.toFile().deleteOnExit()
            Files.writeString(tempFile, smtLibQuery)

            val command = listOf(z3BinaryPath.toString(), "-smt2", tempFile.toString())
            val result = runner.run(
                command = command,
                directory = tempFile.parent,
                timeoutMillis = timeoutMs,
                maxOutputBytes = 256 * 1024,
                maxOutputLines = 1000,
                standardInput = smtLibQuery.toByteArray(Charsets.UTF_8)
            )

            Files.deleteIfExists(tempFile)

            when {
                result.launchError != null -> SmtResult.Unknown("Z3 did not start: ${result.launchError}")
                result.timedOut -> SmtResult.Unknown("Z3 process timed out after ${timeoutMs}ms")
                else -> readVerdict(result.stdout)
            }
        } catch (e: Exception) {
            SmtResult.Unknown("Z3 did not run: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    /**
     * Reads one verdict from Z3's output. Z3 drops an assertion it cannot parse and still answers
     * `sat` for what is left, so an error printed before the verdict makes that verdict worthless.
     * Errors after it are harmless (`get-model` on an unsat query prints one).
     */
    internal fun readVerdict(stdout: String): SmtResult {
        val lines = stdout.lines().map { it.trim() }
        val verdicts = lines.withIndex().filter { it.value in setOf("sat", "unsat", "unknown") }
        if (verdicts.size != 1) {
            return SmtResult.Unknown("expected one Z3 verdict, saw ${verdicts.size}: ${stdout.take(200)}")
        }
        val (at, verdict) = verdicts.single()
        lines.take(at).firstOrNull { it.startsWith("(error") }?.let {
            return SmtResult.Unknown("Z3 rejected part of the query: ${it.take(200)}")
        }
        return when (verdict) {
            "sat" -> SmtResult.Sat(readModel(stdout))
            "unsat" -> SmtResult.Unsat
            else -> SmtResult.Unknown("Z3 could not decide the query")
        }
    }

    /** The values Z3 chose, when the query asked for them with `(get-model)`. */
    private fun readModel(stdout: String): Map<String, String> = MODEL_VALUE.findAll(stdout)
        .associate { it.groupValues[1] to it.groupValues[2].replace(Regex("\\s+"), " ") }

    /**
     * Asks whether [postcondition] can fail when [precondition] and every path constraint hold.
     * Unsat means it cannot. [declarations] are the `(declare-const …)` lines the terms need.
     */
    fun evaluatePathCondition(
        declarations: List<String>,
        precondition: String,
        postcondition: String,
        pathConstraints: List<String>
    ): SmtResult = checkSat(
        (declarations + (listOf(precondition) + pathConstraints + "(not $postcondition)").map { "(assert $it)" } +
            listOf("(check-sat)", "(get-model)")).joinToString("\n")
    )

    /** Contradictions visible without a solver. Only ever answers Unsat, or null for "cannot tell". */
    private fun evaluateDeductively(query: String): SmtResult? {
        // Symbols are case-sensitive in SMT-LIB, and a commented-out assertion asserts nothing.
        val normalized = query.replace(Regex(";[^\n]*"), " ").replace(Regex("\\s+"), " ")
        // Scoped or repeated checks need the solver: an assertion may not apply to every check.
        if ("(push" in normalized || Regex("\\(check-sat").findAll(normalized).count() > 1) return null

        if (normalized.contains("(assert false)") || normalized.contains("(assert (not true))")) {
            return SmtResult.Unsat
        }

        // Detect contradictory inequalities on single variable: (> x A) and (< x B) where A >= B
        val gtPattern = Regex("""\(assert\s*\(\s*>\s*([a-zA-Z0-9_]+)\s+([0-9]+)\s*\)\)""")
        val ltPattern = Regex("""\(assert\s*\(\s*<\s*([a-zA-Z0-9_]+)\s+([0-9]+)\s*\)\)""")

        val gtMatches = gtPattern.findAll(normalized).map { it.groupValues[1] to it.groupValues[2].toLong() }.toList()
        val ltMatches = ltPattern.findAll(normalized).map { it.groupValues[1] to it.groupValues[2].toLong() }.toList()

        for ((varGt, lowerBound) in gtMatches) {
            for ((varLt, upperBound) in ltMatches) {
                if (varGt == varLt && lowerBound >= upperBound) {
                    return SmtResult.Unsat
                }
            }
        }

        // Direct contradiction: one symbol asserted both true and false
        val asserted = Regex("""\(assert \(= ([^\s()]+) (true|false)\)\)""").findAll(normalized)
            .groupBy({ it.groupValues[1] }, { it.groupValues[2] })
        if (asserted.values.any { it.toSet().size == 2 }) {
            return SmtResult.Unsat
        }

        return null
    }

    private companion object {
        val MODEL_VALUE = Regex("""\(define-fun\s+(\S+)\s+\(\)\s+\S+\s+([^\s()]+|\((?:[^()]|\([^()]*\))*\))\s*\)""")
    }
}

// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification

import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

@Charter(
    id = "CH-solver-verdict-01",
    guards = ["SD12-AF-02", "SD7-T-143"],
    statement = "If no solver decided a question, then the answer must be Unknown and nothing built on it may claim a proof or a new branch.",
    hit = "A missing solver, a rejected line, two verdicts or a commented-out assertion never becomes Sat or Unsat; a real verdict does.",
    miss = "A question nobody answered is reported as satisfiable, proved or covered, or a real solver verdict is thrown away.",
    reviewBy = "2027-06-23"
)
class SolverVerdictTest {
    /** A stand-in solver process: answers with [output] for whatever file it is given. */
    private fun solver(output: String): Z3SolverBridge {
        val script = Files.createTempDirectory("solver-").resolve("z3")
        Files.writeString(script, "#!/bin/sh\ncat <<'OUT'\n$output\nOUT\n")
        check(script.toFile().setExecutable(true))
        return Z3SolverBridge(z3BinaryPath = script)
    }

    private val missing = Z3SolverBridge(z3BinaryPath = Path.of("/nonexistent/z3"))

    private val query = "(set-logic QF_LIA)\n(declare-const x Int)\n(assert (> x 0))\n(check-sat)"

    @Test
    fun `a missing solver decides nothing`() {
        assertIs<SmtResult.Unknown>(missing.checkSat(query))
    }

    @Test
    fun `a solver verdict is passed on`() {
        assertEquals(SmtResult.Sat(), solver("sat").checkSat(query))
        assertEquals(SmtResult.Unsat, solver("unsat").checkSat(query))
        assertIs<SmtResult.Unknown>(solver("unknown").checkSat(query))
    }

    @Test
    fun `sat after a rejected assertion is not a verdict`() {
        // Real Z3 5.5.0 output for a query that uses an undeclared constant.
        val rejected = solver("(error \"line 2 column 13: unknown constant y\")\nsat")
        assertIs<SmtResult.Unknown>(rejected.checkSat(query))
        // Asking for a model of an unsat query prints its error after the verdict.
        assertEquals(SmtResult.Unsat, solver("unsat\n(error \"line 5 column 10: model is not available\")").checkSat(query))
        assertIs<SmtResult.Unknown>(solver("sat\nunsat").checkSat(query))
    }

    @Test
    fun `contradictions seen without a solver are real ones`() {
        assertEquals(SmtResult.Unsat, missing.checkSat("(assert (> x 5))(assert (< x 5))(check-sat)"))
        assertEquals(SmtResult.Unsat, missing.checkSat("(assert (= on true))(assert (= on false))(check-sat)"))
        // `X` and `x` are different symbols, a comment asserts nothing, and `or` is not a contradiction.
        assertIs<SmtResult.Unknown>(missing.checkSat("(assert (> X 5))(assert (< x 5))(check-sat)"))
        assertIs<SmtResult.Unknown>(missing.checkSat("; (assert false)\n(assert (> x 5))(check-sat)"))
        assertIs<SmtResult.Unknown>(missing.checkSat("(assert (or (= x true) (= x false)))(check-sat)"))
    }

    @Test
    fun `the values the solver chose are read from its model`() {
        // Real Z3 5.5.0 output.
        val model = "sat\n(\n  (define-fun amount () Real\n    (- 2.0))\n  (define-fun limit () Real\n    (- (/ 5.0 2.0)))\n  (define-fun on () Bool\n    true)\n)"
        val path = listOf(PathCondition("a", "(< amount limit)", true))
        val found = ConcolicPathInversion(solver = solver(model)).invertPath(path, 0)
        assertEquals(mapOf<String, Any>("amount" to "(- 2.0)", "limit" to "(- (/ 5.0 2.0))", "on" to "true"), found.candidateInputs)
        assertEquals(emptyMap<String, Any>(), ConcolicPathInversion(solver = missing).invertPath(path, 0).candidateInputs)
    }

    @Test
    fun `a postcondition holds only when no input breaks it`() {
        val x = listOf("(declare-const x Int)")
        val query = { bridge: Z3SolverBridge -> bridge.evaluatePathCondition(x, "(> x 5)", "(> x 3)", listOf("(< x 9)")) }
        assertEquals(SmtResult.Unsat, query(solver("unsat")))
        assertEquals(SmtResult.Sat(), query(solver("sat")))
        assertIs<SmtResult.Unknown>(query(missing))
        // Two path constraints that cannot both hold are settled without a solver.
        assertEquals(SmtResult.Unsat, missing.evaluatePathCondition(x, "(> x 5)", "true", listOf("(< x 5)")))
    }

    @Test
    fun `a new branch is claimed only when the solver reaches it`() {
        val path = listOf(PathCondition("a", "(> amount 0)", true), PathCondition("b", "(< amount limit)", false))
        val reached = ConcolicPathInversion(solver = solver("sat")).invertPath(path, 1)
        assertTrue(reached.coversNewBranch)
        assertEquals("(< amount limit)", reached.invertedPredicate)
        assertTrue("(declare-const amount Real)" in reached.smtLibQuery && "(declare-const limit Real)" in reached.smtLibQuery)
        assertEquals("(not (> amount 0))", ConcolicPathInversion(solver = missing).invertPath(path, 0).invertedPredicate)
        assertFalse(ConcolicPathInversion(solver = solver("unsat")).invertPath(path, 1).coversNewBranch)
        assertFalse(ConcolicPathInversion(solver = missing).invertPath(path, 1).coversNewBranch)
    }
}

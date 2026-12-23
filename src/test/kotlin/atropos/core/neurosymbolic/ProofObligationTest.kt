// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.neurosymbolic

import atropos.core.verification.Z3SolverBridge
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-proof-obligation-01",
    guards = ["SD12-AF-02"],
    statement = "If a contract is reported as proved, then every obligation in the worktree must have been sent to a solver that found no counterexample.",
    hit = "Only a worktree whose obligations all come back unsat is discharged; a counterexample names the obligation it broke.",
    miss = "Hashing source files counts as a proof, an empty worktree is discharged, or a refuted contract passes.",
    reviewBy = "2027-06-23"
)
class ProofObligationTest {
    /** Finds a counterexample for obligations that contain the word `broken`, proves the rest. */
    private fun solver(): Z3SolverBridge {
        val script = Files.createTempDirectory("solver-").resolve("z3")
        Files.writeString(script, "#!/bin/sh\nif grep -q broken \"$2\"; then echo sat; else echo unsat; fi\n")
        check(script.toFile().setExecutable(true))
        return Z3SolverBridge(z3BinaryPath = script)
    }

    private fun worktree(vararg files: Pair<String, String>): Path {
        val root = Files.createTempDirectory("obligations-")
        files.forEach { (name, text) -> Files.writeString(root.resolve(name), text) }
        return root
    }

    private val obligation = "(declare-const x Int)(assert (> x 0))(check-sat)"

    @Test
    fun `every obligation proved discharges the worktree`() {
        val proof = SmtEquivalenceProver(solver()).dischargeContracts(worktree("a.smt2" to obligation, "b.smt2" to "$obligation ; second"))
        assertTrue(proof.discharged, proof.detail)
        assertEquals("2 obligation(s) proved", proof.detail)
    }

    @Test
    fun `a counterexample refutes and names the obligation`() {
        val proof = SmtEquivalenceProver(solver()).dischargeContracts(worktree("a.smt2" to obligation, "b.smt2" to "$obligation ; broken"))
        assertFalse(proof.discharged)
        assertEquals("b.smt2", proof.counterExample)
    }

    @Test
    fun `source files without obligations prove nothing`() {
        assertFalse(SmtEquivalenceProver(solver()).dischargeContracts(worktree("Contract.kt" to "interface Contract")).discharged)
        assertFalse(SmtEquivalenceProver(solver()).dischargeContracts(Path.of("/nonexistent/worktree")).discharged)
        val unconnected = SmtEquivalenceProver(solver())
            .dischargeContracts(worktree("a.smt2" to obligation), SmtVerificationBackend.DAFNY)
        assertFalse(unconnected.discharged)
    }

    @Test
    fun `an unanswered obligation stays open`() {
        val nobody = SmtEquivalenceProver(Z3SolverBridge(z3BinaryPath = Path.of("/nonexistent/z3")))
        val proof = nobody.dischargeContracts(worktree("a.smt2" to obligation))
        assertFalse(proof.discharged)
        assertEquals(null, proof.counterExample)
        assertFalse(nobody.verifySmtLibConstraint(obligation).discharged)
    }
}

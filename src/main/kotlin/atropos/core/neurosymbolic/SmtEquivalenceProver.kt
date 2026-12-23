/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.neurosymbolic

import atropos.core.verification.SmtResult
import atropos.core.verification.Z3SolverBridge
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import kotlin.io.path.extension

enum class SmtVerificationBackend {
    Z3, DAFNY, JAVA_PATHFINDER, INTERNAL_SMT
}

data class SmtProofResult(
    val discharged: Boolean,
    val proofHash: String,
    val counterExample: String? = null,
    val backend: SmtVerificationBackend = SmtVerificationBackend.INTERNAL_SMT,
    val detail: String = ""
)

/**
 * Discharges proof obligations with a solver. An obligation is an SMT-LIB query that asks for a
 * counterexample: Unsat proves it, Sat refutes it, and anything else leaves it open. Hashing a
 * file is not a proof, so a worktree without obligations is reported as not discharged.
 */
class SmtEquivalenceProver(private val solver: Z3SolverBridge = Z3SolverBridge()) {

    fun selectBackendForToolchain(toolchain: String): SmtVerificationBackend {
        return when (toolchain.lowercase()) {
            "java", "jvm", "kotlin" -> SmtVerificationBackend.JAVA_PATHFINDER
            "dafny" -> SmtVerificationBackend.DAFNY
            "c", "cpp", "rust" -> SmtVerificationBackend.Z3
            else -> SmtVerificationBackend.INTERNAL_SMT
        }
    }

    fun dischargeContracts(
        worktree: Path,
        backend: SmtVerificationBackend = SmtVerificationBackend.INTERNAL_SMT
    ): SmtProofResult {
        if (backend == SmtVerificationBackend.DAFNY || backend == SmtVerificationBackend.JAVA_PATHFINDER) {
            return open("$backend is not connected", backend, emptyList())
        }
        val obligations = if (!Files.isDirectory(worktree)) emptyList() else Files.walk(worktree).use { paths ->
            paths.filter { Files.isRegularFile(it) && it.extension == "smt2" }.toList().sorted()
        }
        if (obligations.isEmpty()) {
            return open("no .smt2 proof obligation in $worktree", backend, emptyList())
        }
        val verdicts = obligations.map { file ->
            val query = Files.readString(file)
            Triple(worktree.relativize(file).toString(), query, solver.checkSat(query))
        }
        val evidence = verdicts.map { (name, query, verdict) -> "$name\n$query\n$verdict" }
        verdicts.firstOrNull { it.third is SmtResult.Sat }?.let { (name, _, verdict) ->
            return SmtProofResult(false, sha256(evidence), name, backend, "counterexample for $name: ${(verdict as SmtResult.Sat).model}")
        }
        verdicts.firstOrNull { it.third is SmtResult.Unknown }?.let { (name, _, verdict) ->
            return open("$name: ${(verdict as SmtResult.Unknown).reason}", backend, evidence)
        }
        return SmtProofResult(true, sha256(evidence), null, backend, "${verdicts.size} obligation(s) proved")
    }

    fun verifySmtLibConstraint(formula: String): SmtProofResult {
        val verdict = solver.checkSat(formula)
        return SmtProofResult(
            discharged = verdict is SmtResult.Unsat,
            proofHash = sha256(listOf(formula, verdict.toString())),
            counterExample = (verdict as? SmtResult.Sat)?.let { "satisfiable: ${it.model}" },
            detail = verdict.toString()
        )
    }

    private fun open(reason: String, backend: SmtVerificationBackend, evidence: List<String>) =
        SmtProofResult(false, sha256(evidence + reason), null, backend, reason)

    private fun sha256(parts: List<String>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        parts.forEach { digest.update((it + "\u0000").toByteArray(Charsets.UTF_8)) }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

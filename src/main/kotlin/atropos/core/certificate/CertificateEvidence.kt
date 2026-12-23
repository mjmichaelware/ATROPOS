// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.certificate

import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import org.json.JSONObject

/**
 * What a certificate claims besides the commit. A check result must say it passed; anything else
 * (a specification, a toolchain lock, the prompt lineage) is proved by its content alone.
 */
enum class CertificateClaim(val key: String, val isCheckResult: Boolean) {
    SPEC("specHash", false),
    NEGATIVE_SPEC("negativeSpecHash", false),
    SMT_PROOFS("smtProofsHash", true),
    TLA_CHECK("tlaCheckHash", true),
    MUTATION_SCORE("mutationScoreHash", true),
    CHAOS_RECEIPT("chaosReceiptHash", true),
    TOOLCHAIN("toolchainHash", false),
    H0_PROMPT_LINEAGE("h0PromptLineageHash", false),
    CONFIDENCE("confidenceHash", true)
}

/** The files that prove each claim. A claim with no acceptable file is a problem, never a default. */
class CertificateEvidence(private val files: Map<CertificateClaim, Path>) {

    /** Why each unproved claim is unproved. Empty means a certificate may be issued. */
    fun problems(): Map<CertificateClaim, String> =
        CertificateClaim.entries.mapNotNull { claim -> problem(claim)?.let { claim to it } }.toMap()

    /** The proof of every claim, read once, so that what is hashed is what is kept. */
    fun read(): Map<CertificateClaim, ByteArray> {
        val problems = problems()
        check(problems.isEmpty()) {
            "no certificate: " + problems.entries.joinToString("; ") { "${it.key.key}: ${it.value}" }
        }
        return CertificateClaim.entries.associateWith { Files.readAllBytes(files.getValue(it)) }
    }

    private fun problem(claim: CertificateClaim): String? {
        val file = files[claim] ?: return "no evidence file"
        return when {
            !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) -> "evidence file is missing"
            Files.size(file) == 0L -> "evidence file is empty"
            claim.isCheckResult && !recordsAPass(file) -> "evidence does not record \"passed\": true"
            else -> null
        }
    }

    private fun recordsAPass(file: Path): Boolean =
        runCatching { JSONObject(Files.readString(file)).opt("passed") == true }.getOrDefault(false)

    companion object {
        /** Where a project keeps its evidence: one file per claim, named after it, any extension. */
        const val DIRECTORY = ".atropos/evidence/certificate"

        fun inDirectory(directory: Path): CertificateEvidence {
            if (!Files.isDirectory(directory)) return CertificateEvidence(emptyMap())
            val byName = Files.list(directory).use { listing ->
                listing.sorted().toList().groupBy { it.fileName.toString().substringBefore('.') }
            }
            return CertificateEvidence(
                CertificateClaim.entries.mapNotNull { claim ->
                    byName[claim.key]?.singleOrNull()?.let { claim to it }
                }.toMap()
            )
        }
    }
}

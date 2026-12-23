/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.certificate

import atropos.core.neurosymbolic.ZeroEntropyProofCertificateValidator
import java.nio.file.Files
import java.nio.file.Path
import org.json.JSONObject

data class ZeroEntropyCertificate(
    val specHash: String,
    val negativeSpecHash: String,
    val smtProofsHash: String,
    val tlaCheckHash: String,
    val mutationScoreHash: String,
    val chaosReceiptHash: String,
    val toolchainHash: String,
    val h0PromptLineageHash: String,
    val confidenceHash: String,
    val rootCommitHash: String
) {
    fun hashOf(claim: CertificateClaim): String = when (claim) {
        CertificateClaim.SPEC -> specHash
        CertificateClaim.NEGATIVE_SPEC -> negativeSpecHash
        CertificateClaim.SMT_PROOFS -> smtProofsHash
        CertificateClaim.TLA_CHECK -> tlaCheckHash
        CertificateClaim.MUTATION_SCORE -> mutationScoreHash
        CertificateClaim.CHAOS_RECEIPT -> chaosReceiptHash
        CertificateClaim.TOOLCHAIN -> toolchainHash
        CertificateClaim.H0_PROMPT_LINEAGE -> h0PromptLineageHash
        CertificateClaim.CONFIDENCE -> confidenceHash
    }
}

/**
 * SD7-R-094: writes a certificate together with the proofs it rests on, and checks such a bundle.
 * The proofs travel with it, so anyone holding the folder can repeat the check.
 */
class ZeroEntropyCertificateEmitter {

    /** Writes the certificate, its proofs and the bundle; returns the certificate file. */
    fun emit(release: VerifiedRelease, outputDir: Path): Path {
        val certificate = release.certificate
        require(ZeroEntropyProofCertificateValidator.isValid(certificate)) {
            "Zero entropy certificate failed formal validation"
        }
        val proofs = Files.createDirectories(outputDir.resolve(EVIDENCE_DIRECTORY))
        release.evidence.forEach { (claim, bytes) -> Files.write(proofs.resolve(claim.key), bytes) }

        val lines = fields(certificate).joinToString(",\n") { (key, value) -> "  \"$key\": \"$value\"" }
        val file = Files.writeString(outputDir.resolve(CERTIFICATE_FILE), "{\n$lines\n}\n")
        Files.writeString(
            outputDir.resolve(BUNDLE_FILE),
            """{
  "proofSchema": "urn:atropos:proof-carrying-code:v2",
  "merkleRoot": "${computeMerkleRoot(certificate)}",
  "digestAlgorithm": "SHA-256",
  "certificateFile": "$CERTIFICATE_FILE",
  "evidenceDirectory": "$EVIDENCE_DIRECTORY"
}
"""
        )
        return file
    }

    /**
     * Repeats the whole check on a bundle: every proof is present, still records a pass, and hashes
     * to the line of the certificate it stands for; and the root covers exactly those lines.
     */
    fun validateProofBundle(bundleFile: Path): Boolean {
        val directory = bundleFile.toAbsolutePath().parent ?: return false
        val root = json(bundleFile)?.optString("merkleRoot") ?: return false
        val certificate = readCertificate(directory.resolve(CERTIFICATE_FILE)) ?: return false
        if (!ZeroEntropyProofCertificateValidator.isValid(certificate)) return false
        if (root != computeMerkleRoot(certificate)) return false
        val proofs = runCatching {
            CertificateEvidence.inDirectory(directory.resolve(EVIDENCE_DIRECTORY)).read()
        }.getOrNull() ?: return false
        return proofs.all { (claim, bytes) -> sha256(bytes) == certificate.hashOf(claim) }
    }

    fun readCertificate(file: Path): ZeroEntropyCertificate? = json(file)?.let { source ->
        ZeroEntropyCertificate(
            specHash = source.optString("specHash"),
            negativeSpecHash = source.optString("negativeSpecHash"),
            smtProofsHash = source.optString("smtProofsHash"),
            tlaCheckHash = source.optString("tlaCheckHash"),
            mutationScoreHash = source.optString("mutationScoreHash"),
            chaosReceiptHash = source.optString("chaosReceiptHash"),
            toolchainHash = source.optString("toolchainHash"),
            h0PromptLineageHash = source.optString("h0PromptLineageHash"),
            confidenceHash = source.optString("confidenceHash"),
            rootCommitHash = source.optString("rootCommitHash")
        )
    }

    fun computeMerkleRoot(certificate: ZeroEntropyCertificate): String =
        sha256(fields(certificate).joinToString("") { (key, value) -> "$key=$value\n" }.toByteArray(Charsets.UTF_8))

    private fun fields(certificate: ZeroEntropyCertificate): List<Pair<String, String>> =
        CertificateClaim.entries.map { it.key to certificate.hashOf(it) } +
            ("rootCommitHash" to certificate.rootCommitHash)

    private fun json(file: Path): JSONObject? =
        if (!Files.isRegularFile(file)) null else runCatching { JSONObject(Files.readString(file)) }.getOrNull()

    companion object {
        const val CERTIFICATE_FILE = "zero_entropy_proof.json"
        const val BUNDLE_FILE = "proof_bundle.json"
        const val EVIDENCE_DIRECTORY = "evidence"
    }
}

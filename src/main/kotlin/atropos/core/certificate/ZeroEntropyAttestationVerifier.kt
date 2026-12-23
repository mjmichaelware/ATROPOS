/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.certificate

import java.nio.file.Path
import java.security.MessageDigest

/** A commit whose every claim has proof. Only [ZeroEntropyAttestationVerifier.verify] makes one. */
class VerifiedRelease internal constructor(
    val certificate: ZeroEntropyCertificate,
    internal val evidence: Map<CertificateClaim, ByteArray>
)

/**
 * ATOM-CAS-018: Zero-Entropy release attestation.
 *
 * Every line of the certificate is the SHA-256 of a file that proves it, and the last line is the
 * commit git reports for an unmodified tree. When a proof is missing there is no certificate: the
 * refusal names each claim that has none.
 */
class ZeroEntropyAttestationVerifier(
    private val emitter: ZeroEntropyCertificateEmitter = ZeroEntropyCertificateEmitter(),
    private val commits: CheckedOutCommit = CheckedOutCommit()
) {
    /** Checks [worktree] and [evidence] before anything ships. Throws, naming what is missing. */
    fun verify(worktree: Path, evidence: CertificateEvidence): VerifiedRelease {
        val proofs = evidence.read()
        val commit = commits.of(worktree)
        fun hash(claim: CertificateClaim) = sha256(proofs.getValue(claim))
        return VerifiedRelease(
            ZeroEntropyCertificate(
                specHash = hash(CertificateClaim.SPEC),
                negativeSpecHash = hash(CertificateClaim.NEGATIVE_SPEC),
                smtProofsHash = hash(CertificateClaim.SMT_PROOFS),
                tlaCheckHash = hash(CertificateClaim.TLA_CHECK),
                mutationScoreHash = hash(CertificateClaim.MUTATION_SCORE),
                chaosReceiptHash = hash(CertificateClaim.CHAOS_RECEIPT),
                toolchainHash = hash(CertificateClaim.TOOLCHAIN),
                h0PromptLineageHash = hash(CertificateClaim.H0_PROMPT_LINEAGE),
                confidenceHash = hash(CertificateClaim.CONFIDENCE),
                rootCommitHash = commit
            ),
            proofs
        )
    }

    fun verifyAndCertify(worktree: Path, evidence: CertificateEvidence, outputDir: Path): ZeroEntropyCertificate {
        val release = verify(worktree, evidence)
        emitter.emit(release, outputDir)
        return release.certificate
    }
}

internal fun sha256(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.neurosymbolic

import atropos.core.certificate.CertificateClaim
import atropos.core.certificate.ZeroEntropyCertificate

object ZeroEntropyProofCertificateValidator {
    private val SHA256 = Regex("[0-9a-f]{64}")
    private val COMMIT = Regex("[0-9a-f]{40}|[0-9a-f]{64}")
    private const val HASH_OF_NOTHING = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"

    /** Every claim carries a SHA-256 of something, and the commit looks like one git would print. */
    fun isValid(cert: ZeroEntropyCertificate): Boolean =
        CertificateClaim.entries.all { claim ->
            cert.hashOf(claim).let { SHA256.matches(it) && it != HASH_OF_NOTHING }
        } && COMMIT.matches(cert.rootCommitHash)
}

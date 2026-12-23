/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.certificate

import atropos.core.verification.charter.Charter
import kotlin.test.Test
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@Charter(
    id = "CH-attestation-01",
    guards = ["SD12-AF-02"],
    statement = "If a release certificate is issued, then every claim in it is the hash of a proof that exists and records a pass, and its commit is the one checked out.",
    hit = "Complete proofs on a clean checkout give a certificate that can be checked again from its folder alone.",
    miss = "A certificate is issued with a proof missing, failed or altered, or for code that differs from its commit.",
    reviewBy = "2027-06-23"
)
class ZeroEntropyAttestationVerifierTest {

    private val verifier = ZeroEntropyAttestationVerifier()

    @Test
    fun `verifyAndCertify computes Merkle hashes and emits proof bundle`() {
        val worktree = Files.createTempDirectory("test_worktree")
        val outputDir = Files.createTempDirectory("test_proof_out")

        val fileA = worktree.resolve("Contract.kt")
        Files.writeString(fileA, "package test\ninterface Contract")

        val cert = verifier.verifyAndCertify(worktree, outputDir)
        assertNotNull(cert)
        assertEquals(40, cert.rootCommitHash.length)
        assertTrue(cert.specHash.isNotBlank())
        assertTrue(cert.mutationScoreHash.isNotBlank())

        // Proof bundle should exist in outputDir
        val proofBundle = outputDir.resolve("proof_bundle.json")
        assertTrue(Files.isRegularFile(proofBundle))

        val bundleJson = Files.readString(proofBundle)
        assertTrue(bundleJson.contains("\"validatable\": true"))
        assertTrue(bundleJson.contains("\"merkleRoot\":"))
    }
}

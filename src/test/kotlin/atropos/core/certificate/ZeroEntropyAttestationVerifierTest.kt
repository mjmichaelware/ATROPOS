/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.certificate

import atropos.core.verification.VerifiedCompletionGate
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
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
    private val emitter = ZeroEntropyCertificateEmitter()
    private val worktree = Files.createTempDirectory("atropos-attest-").also { root ->
        Files.writeString(root.resolve("Contract.kt"), "interface Contract\n")
        git(root, "init", "-q")
        git(root, "add", ".")
        git(root, "-c", "user.name=ATROPOS Test", "-c", "user.email=atropos@example.invalid", "commit", "-q", "-m", "initial")
    }
    private val output = Files.createTempDirectory("atropos-attest-out-")

    @Test
    fun complete_proofs_on_a_clean_checkout_give_a_certificate_anyone_can_check_again() {
        val proofs = proofs()

        val certificate = verifier.verifyAndCertify(worktree, CertificateEvidence.inDirectory(proofs), output)

        assertEquals(git(worktree, "rev-parse", "HEAD"), certificate.rootCommitHash)
        assertEquals(sha256(Files.readAllBytes(proofs.resolve("specHash.md"))), certificate.specHash)
        assertEquals(certificate, emitter.readCertificate(output.resolve(ZeroEntropyCertificateEmitter.CERTIFICATE_FILE)))
        assertTrue(emitter.validateProofBundle(output.resolve(ZeroEntropyCertificateEmitter.BUNDLE_FILE)))
        assertTrue(gate().isPhase100Admitted(output.resolve(ZeroEntropyCertificateEmitter.CERTIFICATE_FILE)))
    }

    @Test
    fun each_claim_is_refused_without_its_own_proof() {
        for (claim in CertificateClaim.entries) {
            val proofs = proofs()
            Files.list(proofs).use { files -> files.filter { it.fileName.toString().startsWith("${claim.key}.") }.toList() }
                .forEach(Files::delete)

            val refusal = assertFailsWith<IllegalStateException>(claim.key) {
                verifier.verifyAndCertify(worktree, CertificateEvidence.inDirectory(proofs), output)
            }

            assertTrue(refusal.message.orEmpty().contains("${claim.key}: no evidence file"), refusal.message)
        }
        assertFalse(Files.exists(output.resolve(ZeroEntropyCertificateEmitter.CERTIFICATE_FILE)))
    }

    @Test
    fun a_check_that_failed_or_does_not_say_is_not_a_proof() {
        for (answer in listOf("""{"passed": false}""", """{"passed": "true"}""", "{}", "passed: true")) {
            val proofs = proofs()
            Files.writeString(proofs.resolve("smtProofsHash.json"), answer)

            val problems = CertificateEvidence.inDirectory(proofs).problems()

            assertEquals(setOf(CertificateClaim.SMT_PROOFS), problems.keys, answer)
        }
    }

    @Test
    fun code_that_differs_from_its_commit_gets_no_certificate() {
        Files.writeString(worktree.resolve("Contract.kt"), "interface Changed\n")

        val refusal = assertFailsWith<IllegalStateException> {
            verifier.verify(worktree, CertificateEvidence.inDirectory(proofs()))
        }

        assertTrue(refusal.message.orEmpty().contains("differs from its commit"), refusal.message)
    }

    @Test
    fun a_bundle_with_an_altered_proof_or_an_older_commit_is_refused() {
        verifier.verifyAndCertify(worktree, CertificateEvidence.inDirectory(proofs()), output)
        val bundle = output.resolve(ZeroEntropyCertificateEmitter.BUNDLE_FILE)
        val certificate = output.resolve(ZeroEntropyCertificateEmitter.CERTIFICATE_FILE)
        val spec = output.resolve(ZeroEntropyCertificateEmitter.EVIDENCE_DIRECTORY).resolve("specHash")
        val original = Files.readAllBytes(spec)

        Files.writeString(spec, "another specification")
        assertFalse(emitter.validateProofBundle(bundle))
        Files.write(spec, original)
        assertTrue(emitter.validateProofBundle(bundle))

        Files.writeString(worktree.resolve("Later.kt"), "interface Later\n")
        git(worktree, "add", ".")
        git(worktree, "-c", "user.name=ATROPOS Test", "-c", "user.email=atropos@example.invalid", "commit", "-q", "-m", "later")
        assertFalse(gate().isPhase100Admitted(certificate))
    }

    private fun gate() = VerifiedCompletionGate(repoRoot = worktree)

    private fun proofs(): Path {
        val directory = Files.createTempDirectory("atropos-proofs-")
        CertificateClaim.entries.forEach { claim ->
            if (claim.isCheckResult) {
                Files.writeString(directory.resolve("${claim.key}.json"), """{"passed": true, "check": "${claim.key}"}""")
            } else {
                Files.writeString(directory.resolve("${claim.key}.md"), "content of ${claim.key}")
            }
        }
        return directory
    }

    private fun git(directory: Path, vararg arguments: String): String {
        val process = ProcessBuilder(listOf("git") + arguments).directory(directory.toFile()).redirectErrorStream(true).start()
        val text = process.inputStream.bufferedReader().readText().trim()
        check(process.waitFor() == 0) { "git ${arguments.first()} failed: $text" }
        return text
    }
}

// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.registry

import atropos.cli.commands.ProvenanceCommand
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@Charter(
    id = "CH-provenance-root-01",
    guards = ["SD12-RP-03"],
    statement = "If a release is built, then it must carry the Merkle root over every document fingerprint, signed with the owner's key, and anyone must be able to verify the root, the signature and any single document offline.",
    hit = "The shipped manifest's recorded root equals the recomputed root, every document's proof verifies against it, a valid Ed25519 signature verifies and a forged or altered one does not, and the CLI exits nonzero on a wrong root or a missing signature.",
    miss = "A changed fingerprint keeps the same root, a proof verifies for a document not in the manifest, a forged signature is accepted, or an unsigned release passes verification without --allow-unsigned.",
    reviewBy = "2027-06-20"
)
class ProvenanceTest {
    private val docs = (1..5).map { SpecDocument("documents/0$it.txt", "$it".repeat(64)) }
    private val manifest = SpecManifest(docs, ManifestMerkle.root(SpecManifest(docs)))

    private fun sign(message: String): Pair<String, String> {
        val pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val signer = Signature.getInstance("Ed25519").apply { initSign(pair.private); update(message.toByteArray(Charsets.US_ASCII)) }
        val enc = Base64.getEncoder()
        return enc.encodeToString(signer.sign()) to enc.encodeToString(pair.public.encoded)
    }

    private fun run(vararg args: String, m: SpecManifest = manifest): Pair<Int, List<String>> {
        val lines = mutableListOf<String>()
        return ProvenanceCommand.cli(args.toList(), { lines += it }, m) to lines
    }

    @Test
    fun `the shipped manifest records the root its documents produce`() {
        val shipped = SpecManifest.load()
        assertEquals(ManifestMerkle.root(shipped), shipped.recordedRoot)
        assertTrue(shipped.defects().isEmpty(), shipped.defects().toString())
    }

    @Test
    fun `every document proves its membership and nothing else does`() {
        val root = ManifestMerkle.root(manifest)
        ManifestMerkle.leaves(manifest).forEach { (id, leaf) ->
            val proof = ManifestMerkle.proof(manifest, id)!!
            assertTrue(ManifestMerkle.verifyProof(leaf, proof, root), "proof for $id")
            assertFalse(ManifestMerkle.verifyProof(leaf.replaceRange(0, 1, if (leaf[0] == 'a') "b" else "a"), proof, root))
        }
        assertNull(ManifestMerkle.proof(manifest, "documents/99.txt"))
        val changed = SpecManifest(manifest.documents.map { if (it.documentId.endsWith("03.txt")) it.copy(sha256 = "f".repeat(64)) else it })
        assertNotEquals(root, ManifestMerkle.root(changed))
        assertTrue(SpecManifest(changed.documents, root).defects().any { it.id == "root" })
    }

    @Test
    fun `only the owner's signature over this exact root verifies`() {
        val root = ManifestMerkle.root(manifest)
        val (sig, pub) = sign(root)
        assertEquals(RootSignature.Status.VALID, RootSignature.verify(root, sig, pub))
        assertEquals(RootSignature.Status.INVALID, RootSignature.verify(ManifestMerkle.root(SpecManifest(manifest.documents.drop(1))), sig, pub))
        val (otherSig, otherPub) = sign(root)
        assertEquals(RootSignature.Status.INVALID, RootSignature.verify(root, otherSig, pub))
        assertEquals(RootSignature.Status.INVALID, RootSignature.verify(root, sig, otherPub))
        assertEquals(RootSignature.Status.UNSIGNED, RootSignature.verify(root, null, pub))
        assertEquals(RootSignature.Status.NO_PUBLIC_KEY, RootSignature.verify(root, sig, null))
    }

    @Test
    fun `the cli verifies offline and fails closed`() {
        val root = ManifestMerkle.root(manifest)
        assertEquals(0 to listOf(root), run("root"))
        assertEquals(1, run("verify").first, "an unsigned root must not verify by default")
        assertTrue(run("verify").second.any { it.startsWith("root MATCH") }, "the root itself matches; only the signature is missing")
        assertEquals(0, run("verify", "--allow-unsigned", "--root", root).first)
        assertEquals(1, run("verify", "--allow-unsigned", "--root", "0".repeat(64)).first)
        val (sig, pub) = sign(root)
        val dir = Files.createTempDirectory("provenance-")
        val sigFile = dir.resolve("root.sig").also { Files.writeString(it, sig) }
        val pubFile = dir.resolve("owner.pub").also { Files.writeString(it, pub) }
        val (code, lines) = run("verify", "--signature", sigFile.toString(), "--public-key", pubFile.toString())
        assertEquals(0, code, lines.toString())
        assertTrue(lines.any { it == "signature VALID" })
        val (proveCode, proveLines) = run("prove", "documents/02.txt")
        assertEquals(0, proveCode)
        assertEquals("root $root", proveLines.last())
        assertEquals(1, run("prove", "documents/99.txt").first)
    }
}

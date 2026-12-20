// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.registry

import atropos.datacenter.fingerprint.FingerprintBinder
import atropos.datacenter.storage.ContentAddressableStorageMerkleValidator
import java.security.MessageDigest

/**
 * SD12-RP-03. One root over every spec document. Leaves are [FingerprintBinder.documentLeaf] in
 * document-id order; levels are built by [ContentAddressableStorageMerkleValidator.computeMerkleRoot]
 * (an odd node pairs with itself). A proof shows one document belongs to the root without
 * revealing any other document's text.
 */
object ManifestMerkle {
    data class ProofStep(val sibling: String, val siblingOnLeft: Boolean)

    private val tree = ContentAddressableStorageMerkleValidator()

    fun leaves(manifest: SpecManifest): List<Pair<String, String>> =
        manifest.documents.sortedBy { it.documentId }.map { it.documentId to FingerprintBinder.documentLeaf(it.documentId, it.sha256) }

    fun root(manifest: SpecManifest): String = tree.computeMerkleRoot(leaves(manifest).map { it.second })

    /** Sibling path from [documentId]'s leaf to the root, or null when the manifest lacks it. */
    fun proof(manifest: SpecManifest, documentId: String): List<ProofStep>? {
        var level = leaves(manifest).map { it.second }
        var index = leaves(manifest).indexOfFirst { it.first == documentId }
        if (index < 0) return null
        val steps = mutableListOf<ProofStep>()
        while (level.size > 1) {
            steps += if (index % 2 == 0) ProofStep(level.getOrElse(index + 1) { level[index] }, siblingOnLeft = false)
            else ProofStep(level[index - 1], siblingOnLeft = true)
            level = level.indices.step(2).map { i -> node(level[i], level.getOrElse(i + 1) { level[i] }) }
            index /= 2
        }
        return steps
    }

    fun verifyProof(leaf: String, proof: List<ProofStep>, root: String): Boolean =
        proof.fold(leaf.lowercase()) { acc, step -> if (step.siblingOnLeft) node(step.sibling, acc) else node(acc, step.sibling) } == root.lowercase()

    private fun node(left: String, right: String): String =
        MessageDigest.getInstance("SHA-256").digest((left + right).toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}

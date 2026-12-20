// SPDX-License-Identifier: AGPL-3.0-only
package atropos.cli.commands

import atropos.core.registry.ManifestMerkle
import atropos.core.registry.RootSignature
import atropos.core.registry.SourceAuthorityLaw
import atropos.core.registry.SpecManifest
import java.nio.file.Files
import java.nio.file.Path

/**
 * SD12-RP-03. `atropos provenance root | prove <documentId> | verify [--signature F] [--public-key F]
 * [--root HEX] [--store DIR] [--allow-unsigned]`. Everything here runs offline from the JAR.
 */
object ProvenanceCommand {
    fun cli(args: List<String>, out: (String) -> Unit = ::println, manifest: SpecManifest = SpecManifest.load()): Int =
        when (args.firstOrNull()) {
            "root" -> { out(ManifestMerkle.root(manifest)); 0 }
            "prove" -> prove(args.getOrNull(1), manifest, out)
            "verify" -> verify(args.drop(1), manifest, out)
            else -> { out("usage: atropos provenance root | prove <documentId> | verify [--signature FILE] [--public-key FILE] [--root HEX] [--store DIR] [--allow-unsigned]"); 2 }
        }

    private fun prove(documentId: String?, manifest: SpecManifest, out: (String) -> Unit): Int {
        val doc = documentId?.let { manifest.byId(it) } ?: run { out("unknown document: $documentId"); return 1 }
        val proof = ManifestMerkle.proof(manifest, doc.documentId) ?: return 1
        out("document ${doc.documentId}")
        out("sha256 ${doc.sha256}")
        proof.forEach { out("${if (it.siblingOnLeft) "left " else "right"} ${it.sibling}") }
        out("root ${ManifestMerkle.root(manifest)}")
        return 0
    }

    private fun verify(args: List<String>, manifest: SpecManifest, out: (String) -> Unit): Int {
        fun opt(name: String) = args.indexOf(name).takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }
        fun file(name: String) = opt(name)?.let { Files.readString(Path.of(it)).trim() }
        val computed = ManifestMerkle.root(manifest)
        val claimed = opt("--root")?.lowercase() ?: manifest.recordedRoot
        val rootOk = claimed == computed && manifest.defects().isEmpty()
        out("root ${if (rootOk) "MATCH" else "MISMATCH"} computed=$computed claimed=$claimed")
        val signature = RootSignature.verify(computed, file("--signature"), file("--public-key") ?: RootSignature.shippedPublicKey())
        out("signature $signature")
        val store = opt("--store")?.let { Path.of(it).toAbsolutePath().normalize() }
        val storeOk = store == null || SourceAuthorityLaw(manifest = manifest).judge(store).also { v ->
            v.findings.forEach { out("store ${it.subject}: ${it.problem}") }
            out("store ${if (v.upheld) "UPHELD" else "REJECTED"} documents=${v.documentsChecked} atoms=${v.atomsRecomputed}")
        }.upheld
        val signatureOk = signature == RootSignature.Status.VALID || ("--allow-unsigned" in args && signature == RootSignature.Status.UNSIGNED)
        return if (rootOk && signatureOk && storeOk) 0 else 1
    }
}

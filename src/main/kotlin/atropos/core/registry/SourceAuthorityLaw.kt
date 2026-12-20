// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.registry

import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.security.MessageDigest

/**
 * SD12-RP-06. The judge. It reads the registry (which records) and the manifest, and, when a
 * private spec store is checked out, the documents themselves; it writes nothing anywhere and
 * acts on nothing. The proposal gate (which acts) is the only component that may refuse a change.
 */
class SourceAuthorityLaw(
    private val registry: RequirementsRegistry = RequirementsRegistry.load(),
    private val manifest: SpecManifest = SpecManifest.load()
) {
    data class Finding(val subject: String, val problem: String)

    data class Verdict(val findings: List<Finding>, val documentsChecked: Int, val atomsRecomputed: Int, val storePresent: Boolean) {
        val upheld: Boolean get() = findings.isEmpty()
    }

    /** Judges the registry and manifest; with [store] (a spec-store checkout) also every document and SD12 atom fingerprint. */
    fun judge(store: Path? = storeFromEnv()): Verdict {
        val findings = mutableListOf<Finding>()
        registry.defects().forEach { findings += Finding(it.id, it.problem) }
        manifest.defects().forEach { findings += Finding(it.id, it.problem) }
        if (store == null || !Files.isDirectory(store)) return Verdict(findings, 0, 0, storePresent = false)

        var checked = 0
        for (doc in manifest.documents) {
            val file = store.resolve(doc.documentId).normalize()
            if (!file.startsWith(store.normalize()) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                findings += Finding(doc.documentId, "missing from the spec store"); continue
            }
            checked++
            val actual = sha256(Files.readAllBytes(file))
            if (actual != doc.sha256) findings += Finding(doc.documentId, "store copy hashes to ${actual.take(12)}, manifest says ${doc.sha256.take(12)}")
        }
        val recomputed = recomputeAtoms(store, findings)
        return Verdict(findings, checked, recomputed, storePresent = true)
    }

    /** Recomputes each registry atom whose source document is in the store and compares fingerprints. */
    private fun recomputeAtoms(store: Path, findings: MutableList<Finding>): Int {
        var count = 0
        for ((prefix, documentId) in ATOM_SOURCES) {
            val file = store.resolve(documentId)
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) continue
            val sections = atomSections(Files.readString(file))
            registry.requirements.filter { it.id.startsWith(prefix) }.forEach { r ->
                count++
                val section = sections[r.id]
                when {
                    section == null -> findings += Finding(r.id, "registry holds it but $documentId has no such atom")
                    sha256(section.toByteArray()) != r.sourceFingerprint -> findings += Finding(r.id, "source text changed since the registry recorded it")
                }
            }
            sections.keys.filter { registry.byId(it) == null }.forEach { findings += Finding(it, "$documentId defines it but the registry does not") }
        }
        return count
    }

    companion object {
        const val STORE_ENV = "ATROPOS_SPEC_DIR"
        private val ATOM_HEADING = Regex("""^### (SD\d+-[A-Z]{2}-\d{2}) — """, RegexOption.MULTILINE)

        /** Registry id prefix to the spec-store document its atoms are fingerprinted from. */
        val ATOM_SOURCES = mapOf("SD12-" to "documents/73-source-document-12.md")

        fun storeFromEnv(env: Map<String, String> = System.getenv()): Path? =
            env[STORE_ENV]?.trim()?.takeIf { it.isNotEmpty() }?.let { Path.of(it).toAbsolutePath().normalize() }

        /** Each atom's text: from its heading to the next atom heading, or to the end of the document. */
        fun atomSections(text: String): Map<String, String> {
            val heads = ATOM_HEADING.findAll(text).toList()
            return heads.mapIndexed { i, m -> m.groupValues[1] to text.substring(m.range.first, heads.getOrNull(i + 1)?.range?.first ?: text.length) }.toMap()
        }

        fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}

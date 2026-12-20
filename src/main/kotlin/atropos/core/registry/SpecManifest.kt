// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.registry

import org.json.JSONObject

/** One spec document as the manifest knows it: a path inside the private spec store and its sha256. */
data class SpecDocument(val documentId: String, val sha256: String)

/**
 * SD12-RP-06. The fingerprints of every spec document, shipped without any of their text. The
 * documents themselves live only in the private spec store; the manifest lets a judge confirm a
 * checked-out store is the one the registry was built from.
 */
class SpecManifest(val documents: List<SpecDocument>, val recordedRoot: String? = null) {
    private val byId = documents.associateBy { it.documentId }

    fun byId(documentId: String): SpecDocument? = byId[documentId]

    /** Manifest rows that could not be trusted: duplicate ids, bad hashes, unsafe paths. */
    fun defects(): List<RegistryDefect> = buildList {
        documents.groupBy { it.documentId }.filterValues { it.size > 1 }.keys.forEach { add(RegistryDefect(it, "document appears more than once")) }
        documents.forEach { d ->
            if (!SHA256.matches(d.sha256)) add(RegistryDefect(d.documentId, "sha256 is not 64 lowercase hex"))
            if (d.documentId.startsWith("/") || d.documentId.split('/').any { it == ".." }) add(RegistryDefect(d.documentId, "path escapes the store"))
        }
        val computed = ManifestMerkle.root(this@SpecManifest)
        if (recordedRoot != null && recordedRoot != computed) add(RegistryDefect("root", "recorded root ${recordedRoot.take(12)} differs from computed ${computed.take(12)}"))
    }

    companion object {
        const val RESOURCE = "/atropos/registry/manifest.json"
        private val SHA256 = Regex("[0-9a-f]{64}")

        /** The manifest shipped in the JAR; no file on disk is consulted. */
        fun load(): SpecManifest {
            val stream = SpecManifest::class.java.getResourceAsStream(RESOURCE)
                ?: error("spec manifest missing from the build ($RESOURCE)")
            return parse(stream.bufferedReader().use { it.readText() })
        }

        fun parse(json: String): SpecManifest {
            val obj = JSONObject(json)
            val arr = obj.getJSONArray("documents")
            return SpecManifest((0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                SpecDocument(o.getString("documentId"), o.getString("sha256").lowercase())
            }, obj.optString("root").takeIf { it.isNotBlank() }?.lowercase())
        }
    }
}

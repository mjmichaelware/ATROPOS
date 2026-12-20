// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.registry

import org.json.JSONObject

/** How much it takes to change a requirement (SD12-RP-04): CORE is owner-only, REQUIREMENT a 75% committee, ORDINARY a majority. */
enum class RequirementTier { CORE, REQUIREMENT, ORDINARY }

/**
 * OPEN: specified, not built. BUILT: code exists and a charter test guards it. NEEDS_STATEMENT:
 * carried over from the August 2026 obligation registry; it counts for nothing until restated as
 * one sentence and re-checked.
 */
enum class RequirementStatus { OPEN, BUILT, NEEDS_STATEMENT }

data class Requirement(
    val id: String,
    val tier: RequirementTier,
    val statement: String?,
    val charterId: String?,
    val checkRef: String?,
    val sourceFingerprint: String,
    val owner: String?,
    val status: RequirementStatus
)

data class RegistryDefect(val id: String, val problem: String)

/**
 * SD12-RP-01. The engine's single source of requirements, shipped inside the JAR. Every entry has
 * one plain-language statement; the spec documents themselves are never read. Fingerprints tie
 * each entry to its source text in the private spec store without shipping that text.
 */
class RequirementsRegistry(val requirements: List<Requirement>) {
    private val index = requirements.associateBy { it.id }

    fun byId(id: String): Requirement? = index[id]

    /** Entries whose statement is missing (and not marked NEEDS_STATEMENT), or longer than one sentence. */
    fun defects(): List<RegistryDefect> = buildList {
        requirements.groupBy { it.id }.filterValues { it.size > 1 }.keys.forEach { add(RegistryDefect(it, "id appears more than once")) }
        requirements.forEach { r ->
            if (!FINGERPRINT.matches(r.sourceFingerprint)) add(RegistryDefect(r.id, "source fingerprint is not a sha256"))
            when {
                r.statement == null && r.status != RequirementStatus.NEEDS_STATEMENT -> add(RegistryDefect(r.id, "no statement"))
                r.statement != null && sentences(r.statement) > 1 -> add(RegistryDefect(r.id, "statement has ${sentences(r.statement)} sentences; restate it as one"))
                r.status == RequirementStatus.BUILT && (r.charterId == null || r.checkRef == null) -> add(RegistryDefect(r.id, "BUILT without a charter and a check"))
            }
        }
    }

    /** Requirements whose recorded fingerprint differs from [manifest] (id to sha256), or that the manifest lacks. */
    fun verifyFingerprints(manifest: Map<String, String>): List<RegistryDefect> = requirements.mapNotNull { r ->
        when (val expected = manifest[r.id]) {
            null -> RegistryDefect(r.id, "not in the manifest")
            r.sourceFingerprint -> null
            else -> RegistryDefect(r.id, "fingerprint ${r.sourceFingerprint.take(12)} differs from manifest ${expected.take(12)}")
        }
    }

    /** Ids among [ids] that the registry cannot resolve. */
    fun unresolved(ids: Collection<String>): List<String> = ids.filter { it !in index }.distinct().sorted()

    companion object {
        const val RESOURCE = "/atropos/registry/requirements.json"
        private val FINGERPRINT = Regex("[0-9a-f]{64}")
        private val SENTENCE_END = Regex("""[.!?](\s|$)""")

        fun sentences(text: String): Int = maxOf(1, SENTENCE_END.findAll(text.trim()).count())

        /** The registry shipped in the JAR; no file on disk is consulted. */
        fun load(): RequirementsRegistry {
            val stream = RequirementsRegistry::class.java.getResourceAsStream(RESOURCE)
                ?: error("requirements registry missing from the build ($RESOURCE)")
            return parse(stream.bufferedReader().use { it.readText() })
        }

        fun parse(json: String): RequirementsRegistry {
            val arr = JSONObject(json).getJSONArray("requirements")
            return RequirementsRegistry((0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Requirement(
                    id = o.getString("id"),
                    tier = RequirementTier.valueOf(o.getString("tier")),
                    statement = o.optString("statement").takeIf { o.has("statement") && !o.isNull("statement") && it.isNotBlank() },
                    charterId = o.optString("charterId").takeIf { !o.isNull("charterId") && it.isNotBlank() },
                    checkRef = o.optString("checkRef").takeIf { !o.isNull("checkRef") && it.isNotBlank() },
                    sourceFingerprint = o.getString("sourceFingerprint"),
                    owner = o.optString("owner").takeIf { !o.isNull("owner") && it.isNotBlank() },
                    status = RequirementStatus.valueOf(o.getString("status"))
                )
            })
        }
    }
}

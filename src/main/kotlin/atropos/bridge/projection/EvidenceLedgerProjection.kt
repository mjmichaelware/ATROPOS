/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.bridge.projection

import atropos.bridge.http.JsonWriter
import atropos.core.evaluation.EvidenceStore
import atropos.core.evaluation.EvidenceVerification
import atropos.core.evaluation.StoredEvidence
import atropos.core.memory.MemoryRecord
import atropos.core.phase20.ImprovementProposal
import atropos.core.phase20.StructuralManifest
import atropos.core.security.RedactionFilter
import java.time.Instant

/**
 * Projects the evidence ledger onto the wire: the stored evidence, what was remembered, and the
 * proposals. `ADD-W-020` requires browsing them without an engine fork; everything here is read-only.
 */
class EvidenceLedgerProjection(
    private val redactionFilter: RedactionFilter = RedactionFilter()
) {
    fun render(store: EvidenceStore, memory: List<MemoryRecord>, proposals: List<ImprovementProposal>): String {
        val objects = store.objects()
        val kinds = objects.groupingBy { it.kind?.name ?: UNKNOWN }.eachCount().toSortedMap()
        return JsonWriter.obj(
            "ok" to JsonWriter.bool(true),
            "totalObjects" to JsonWriter.num(objects.size),
            "byKind" to JsonWriter.arr(kinds.map { (kind, count) -> JsonWriter.obj("kind" to JsonWriter.str(kind), "count" to JsonWriter.num(count)) }),
            "items" to JsonWriter.arr(objects.take(LIMIT).map(::item)),
            "memoryLedger" to JsonWriter.arr(memory.take(LIMIT).map(::remembered)),
            "proposalStore" to JsonWriter.arr(proposals.takeLast(LIMIT).map(::proposed))
        )
    }

    /** Only the stored evidence. */
    fun renderList(store: EvidenceStore): String = JsonWriter.obj(
        "ok" to JsonWriter.bool(true),
        "items" to JsonWriter.arr(store.objects(LIMIT).map(::item))
    )

    private fun item(stored: StoredEvidence): String = JsonWriter.obj(
        "id" to JsonWriter.str(stored.hash),
        "kind" to JsonWriter.str(stored.kind?.name ?: UNKNOWN),
        "path" to JsonWriter.str(".atropos/evidence/${stored.hash.take(2)}/${stored.hash}"),
        "sha256" to JsonWriter.str(stored.hash),
        "bytes" to JsonWriter.num(stored.bytes),
        "createdAt" to JsonWriter.str(stored.storedAt.toString()),
        "source" to JsonWriter.str("evidence store")
    )

    private fun remembered(record: MemoryRecord): String = JsonWriter.obj(
        "id" to JsonWriter.str(record.id),
        "kind" to JsonWriter.str(record.kind.name),
        "title" to JsonWriter.str(redactionFilter.redact(record.title)),
        "sha256" to JsonWriter.str(record.contentSha256),
        "createdAt" to JsonWriter.str(Instant.ofEpochMilli(record.createdAtEpochMs).toString())
    )

    private fun proposed(proposal: ImprovementProposal): String = JsonWriter.obj(
        "id" to JsonWriter.str(proposal.id),
        "summary" to JsonWriter.str(redactionFilter.redact(proposal.summary)),
        "status" to JsonWriter.str(proposal.state.name),
        "createdAt" to JsonWriter.str(proposal.createdAt.toString())
    )

    /**
     * Renders the evidence verification result.
     */
    fun renderVerification(verification: EvidenceVerification): String = JsonWriter.obj(
        "ok" to JsonWriter.bool(verification.intact),
        "cited" to JsonWriter.num(verification.cited),
        "missing" to JsonWriter.arr(verification.missing.map { JsonWriter.str(it) }),
        "corrupt" to JsonWriter.arr(verification.corrupt.map { JsonWriter.str(it) }),
        "intact" to JsonWriter.bool(verification.intact)
    )

    /**
     * Renders a structural manifest.
     */
    fun renderManifest(manifest: StructuralManifest): String = JsonWriter.obj(
        "documentHash" to JsonWriter.str(manifest.documentHash),
        "regions" to JsonWriter.arr(manifest.regions.map { region ->
            JsonWriter.obj(
                "type" to JsonWriter.str(region.type.name),
                "startByteOffset" to JsonWriter.num(region.startByteOffset),
                "endByteOffset" to JsonWriter.num(region.endByteOffset),
                "parentHash" to JsonWriter.nullable(region.parentHash)
            )
        })
    )

    private companion object {
        const val LIMIT = 200
        const val UNKNOWN = "UNKNOWN"
    }
}

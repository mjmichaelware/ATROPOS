/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.monitor

import atropos.core.memory.MemoryKind
import atropos.core.memory.MemoryRecord
import java.time.Instant

/** The monitor's view of what the engine wrote down while it worked. Notes that belong to no stage are left out. */
object ActivityFromMemory {
    private val OUTCOME = Regex("""(?m)^(?:state|status|success|outcome|result)=(\S+)""")

    fun stream(records: List<MemoryRecord>): ActivityStream = ActivityStream(
        records.mapNotNull { record ->
            val stage = stageOf(record.kind) ?: return@mapNotNull null
            ActivityEvent(
                id = record.id,
                at = Instant.ofEpochMilli(record.createdAtEpochMs),
                stage = stage,
                subject = record.subjectId ?: record.title,
                outcome = OUTCOME.find(record.body)?.groupValues?.get(1) ?: "recorded",
                detail = record.title
            )
        }
    )

    private fun stageOf(kind: MemoryKind): ActivityStage? = when (kind) {
        MemoryKind.DECISION -> ActivityStage.PLAN
        MemoryKind.ROUTE -> ActivityStage.PROVIDER
        MemoryKind.TOOL -> ActivityStage.TOOL
        MemoryKind.REPAIR -> ActivityStage.DIFF
        MemoryKind.VERIFICATION -> ActivityStage.VERIFIER
        MemoryKind.BATCH, MemoryKind.JOB, MemoryKind.QUEUE -> ActivityStage.NODE_PROGRESS
        else -> null
    }
}

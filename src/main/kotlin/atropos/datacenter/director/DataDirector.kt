package atropos.datacenter.director

import atropos.datacenter.auditor.DataAuditor
import atropos.datacenter.harvester.ApiQuotaState
import atropos.datacenter.shipper.HuggingFaceShipper
import atropos.datacenter.shipper.DatasetTranslator

/**
 * Ultimate Data Director.
 * Top executive of the ATROPOS Data Center hierarchy.
 * Oversees the DataAuditor and streams approved, high-merit training data
 * to Hugging Face and other external datasets.
 */
class DataDirector(
    val auditor: DataAuditor,
    val hfShipper: HuggingFaceShipper,
    val translator: DatasetTranslator = DatasetTranslator
) {
    enum class TargetEgress { HUGGING_FACE, ARROW_LAKEHOUSE, LOCAL_PARQUET }

    data class IngestionReceipt(
        val atomId: String,
        val transmitted: Boolean,
        val target: TargetEgress,
        val auditVerdict: DataAuditor.Verdict,
        val directorNotes: String
    )

    fun receiveAndDispatch(
        rawRecord: MutableMap<String, Any?>,
        quota: ApiQuotaState?,
        target: TargetEgress = TargetEgress.HUGGING_FACE
    ): IngestionReceipt {
        val auditResult = auditor.auditRecord(
            rawRecord,
            platform = rawRecord["platform"]?.toString().orEmpty(),
            repo = rawRecord["repository"]?.toString().orEmpty(),
            quota = quota
        )

        if (auditResult.verdict != DataAuditor.Verdict.APPROVE) {
            return IngestionReceipt(
                atomId = rawRecord["atom_id"]?.toString() ?: "UNKNOWN",
                transmitted = false,
                target = target,
                auditVerdict = auditResult.verdict,
                directorNotes = "VETOED by Auditor: ${auditResult.rationale}"
            )
        }

        val translated = translator.toParquetRow(rawRecord)
        val success = when (target) {
            TargetEgress.HUGGING_FACE -> hfShipper.streamBatch(listOf(translated))
            // No writer exists for these two yet, so nothing can have been stored there.
            TargetEgress.ARROW_LAKEHOUSE, TargetEgress.LOCAL_PARQUET -> false
        }

        return IngestionReceipt(
            atomId = rawRecord["atom_id"]?.toString() ?: "UNKNOWN",
            transmitted = success,
            target = target,
            auditVerdict = auditResult.verdict,
            directorNotes = "${if (success) "Shipped" else "NOT shipped"} to $target; approved with ${auditResult.managerQuorum.approvalCount} votes."
        )
    }
}

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.planning

import atropos.core.verification.charter.Charter
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

@Charter(
    id = "CH-step-evidence-01",
    guards = ["SD12-TT-07"],
    statement = "If a gate accepts the record of a step as evidence, then that record is the step's last one, is not a failure, and names files that have not changed since.",
    hit = "A recorded success with unchanged files is accepted; no record, a failure, a damaged record or a changed file is not.",
    miss = "A gate accepts a step nobody recorded, one that failed, or one whose files were changed afterwards.",
    reviewBy = "2027-06-23"
)
class StepEvidenceLogTest {
    private val root = Files.createTempDirectory("atropos-step-evidence-")
    private val source = root.resolve("src/A.kt").also {
        Files.createDirectories(it.parent)
        Files.writeString(it, "class A\n")
    }

    private fun record(kind: String, detail: String = "done") =
        ExecutionEvidence(nodeId = "n1", kind = kind, detail = detail, relatedPaths = listOf("src/A.kt"))

    @Test
    fun a_recorded_success_with_unchanged_files_is_evidence_to_a_new_reader() {
        StepEvidenceLog(root).append("n1", record(StepEvidenceLog.COMPLETION, "line one\nline two\tend"))

        assertNull(StepEvidenceLog(root).problem("n1"))
    }

    @Test
    fun a_step_nobody_recorded_has_no_evidence() {
        StepEvidenceLog(root).append("n1", record(StepEvidenceLog.COMPLETION))

        assertEquals("no record that this step ran", StepEvidenceLog(root).problem("n2"))
    }

    @Test
    fun only_the_last_record_counts() {
        val log = StepEvidenceLog(root)
        log.append("n1", record(StepEvidenceLog.COMPLETION))
        log.append("n1", record(StepEvidenceLog.FAILURE, "tests broke"))
        assertTrue(log.problem("n1").orEmpty().contains("tests broke"), log.problem("n1"))

        log.append("n1", record(StepEvidenceLog.COMPLETION))
        assertNull(log.problem("n1"))
    }

    @Test
    fun a_file_changed_after_the_step_is_named() {
        val log = StepEvidenceLog(root)
        log.append("n1", record(StepEvidenceLog.COMPLETION))
        Files.writeString(source, "class Changed\n")
        assertEquals("files changed after the step was recorded: src/A.kt", log.problem("n1"))

        Files.delete(source)
        assertEquals("files changed after the step was recorded: src/A.kt", log.problem("n1"))
    }

    @Test
    fun a_damaged_or_cut_off_record_is_not_evidence() {
        val file = StepEvidenceLog(root).append("n1", record(StepEvidenceLog.COMPLETION))
        Files.write(file, byteArrayOf(0x66, 0xFF.toByte(), 0x00, 0xC3.toByte()))
        assertEquals("the record of this step is unreadable", StepEvidenceLog(root).problem("n1"))

        Files.writeString(file, "\n")
        assertEquals("the record of this step is empty", StepEvidenceLog(root).problem("n1"))
    }

    @Test
    fun a_step_id_cannot_write_outside_the_evidence_folder() {
        assertFailsWith<IllegalArgumentException> {
            StepEvidenceLog(root).append("../../../outside", record(StepEvidenceLog.COMPLETION))
        }
    }
}

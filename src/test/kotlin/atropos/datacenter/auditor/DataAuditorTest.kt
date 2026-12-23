/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.datacenter.auditor

import atropos.core.verification.charter.Charter
import atropos.datacenter.harvester.ApiQuotaState
import atropos.datacenter.harvester.RepositoryConsentGate
import atropos.datacenter.managers.ManagerVote
import atropos.datacenter.managers.PlatformConsentAndRateGovernor
import kotlin.test.Test
import kotlin.test.assertEquals

@Charter(
    id = "CH-data-auditor-01",
    guards = ["SD12-AF-02"],
    statement = "If a record is approved for shipping, then all five managers judged that record and the quota the platform reported.",
    hit = "A complete, measured record passes; one without a measurement or a problem is stopped, and an unreported quota is no approval.",
    miss = "A record passes on an invented quota, an invented density or a vote nobody cast.",
    reviewBy = "2027-06-23"
)
class DataAuditorTest {
    private val quota = ApiQuotaState("GitHub", 4000, 0L, false)

    @Test
    fun a_complete_measured_record_passes() {
        val result = audit()

        assertEquals(DataAuditor.Verdict.APPROVE, result.verdict, result.rationale)
        assertEquals(5, result.managerQuorum.votes.size)
    }

    @Test
    fun a_record_that_was_never_measured_is_stopped() {
        assertEquals(DataAuditor.Verdict.VETO, audit(change = { remove("process_supervision_density") }).verdict)
        assertEquals(DataAuditor.Verdict.VETO, audit(change = { put("process_supervision_density", 0.2) }).verdict)
    }

    @Test
    fun a_record_without_a_problem_or_an_origin_is_stopped() {
        assertEquals(DataAuditor.Verdict.VETO, audit(change = { put("context", " ") }).verdict)
        assertEquals(DataAuditor.Verdict.VETO, audit(repository = "someone/else").verdict)
    }

    @Test
    fun a_quota_nobody_reported_is_no_approval() {
        val votes = audit(quota = null).managerQuorum.votes

        assertEquals(ManagerVote.Decision.HOLD, votes.single { it.managerName.contains("Consent") }.vote)
    }

    private fun audit(
        repository: String = "owner/project",
        quota: ApiQuotaState? = this.quota,
        change: MutableMap<String, Any?>.() -> Unit = {}
    ): DataAuditor.AuditResult {
        val record = mutableMapOf<String, Any?>(
            "atom_id" to "DC-DOP-001",
            "context" to "The build failed on a missing import and passed once it was added.",
            "reward" to "+1.0",
            "prompt_h0_sha" to "a1b2",
            "process_supervision_density" to 0.9
        ).apply(change)
        val consent = PlatformConsentAndRateGovernor(RepositoryConsentGate(setOf("owner/project"), emptySet()))
        return DataAuditor(consentGovernor = consent).auditRecord(record, "GitHub", repository, quota)
    }
}

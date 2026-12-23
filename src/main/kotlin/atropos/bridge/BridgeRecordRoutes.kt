/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.bridge

import atropos.bridge.http.HttpResponse
import atropos.bridge.http.HttpRoute
import atropos.bridge.projection.DeltaRegisterProjection
import atropos.bridge.projection.EvidenceLedgerProjection
import atropos.bridge.projection.GovernanceRecordProjection
import atropos.core.auth.CascadeResolution
import atropos.core.evaluation.EvidenceStore
import atropos.core.memory.MemoryRecord
import atropos.core.phase20.ImprovementProposal
import atropos.core.phase20.ObservationPeriod
import java.nio.file.Path

/** Reads over what the engine has written down: evidence, changed files, quarantined proposals, and whose rule is in force. */
internal class BridgeRecordRoutes(
    private val repoRoot: Path,
    private val evidenceView: EvidenceLedgerProjection,
    private val proposals: () -> List<ImprovementProposal>,
    private val observationPeriods: () -> List<ObservationPeriod>,
    private val cascade: () -> List<CascadeResolution>,
    private val memory: () -> List<MemoryRecord>
) {
    private val records = GovernanceRecordProjection()

    fun routes(): List<HttpRoute> = listOf(
        HttpRoute("GET", "/v1/evidence/ledger", "stored evidence, what was remembered, and the proposals") {
            HttpResponse.json(evidenceView.render(EvidenceStore(repoRoot), memory(), proposals()))
        },
        HttpRoute("GET", "/v1/evidence/list", "stored evidence, newest first") {
            HttpResponse.json(evidenceView.renderList(EvidenceStore(repoRoot)))
        },
        HttpRoute("GET", "/v1/delta-register", "the files that differ from the last commit") {
            HttpResponse.json(DeltaRegisterProjection(repoRoot).render())
        },
        HttpRoute("GET", "/v1/quarantine", "quarantined proposals and subsystems under observation") {
            HttpResponse.json(records.quarantine(proposals(), observationPeriods()))
        },
        HttpRoute("GET", "/v1/cascade", "which document decides each rule") {
            HttpResponse.json(records.cascade(cascade()))
        }
    )
}

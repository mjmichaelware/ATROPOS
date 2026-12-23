/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.planning

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-step-evidence-01",
    guards = ["SD12-TT-07"],
    statement = "If a gate accepts the record of a step as evidence, then that record is the step's last one, is not a failure, and names files that have not changed since.",
    hit = "A recorded success with unchanged files is accepted; no record, a failure, a damaged record or a changed file is not.",
    miss = "A gate accepts a step nobody recorded, one that failed, or one whose files were changed afterwards.",
    reviewBy = "2027-06-23"
)
class StepEvidenceLogTest

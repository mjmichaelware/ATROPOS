/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.datacenter.auditor

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-data-auditor-01",
    guards = ["SD12-AF-02"],
    statement = "If a record is approved for shipping, then all five managers judged that record and the quota the platform reported.",
    hit = "A complete, measured record passes; one without a measurement or a problem is stopped, and an unreported quota is no approval.",
    miss = "A record passes on an invented quota, an invented density or a vote nobody cast.",
    reviewBy = "2027-06-23"
)
class DataAuditorTest

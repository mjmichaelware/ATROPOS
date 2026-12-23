/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.datacenter.storage

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-backup-row-01",
    guards = ["SD12-HV-04"],
    statement = "If a batch is sent to the backup store, then the row is valid JSON that holds every record of the batch.",
    hit = "One record is stored as it is, several become a list in their order, and odd names stay inside their text.",
    miss = "A batch of several records is glued into broken JSON, so the backup refuses it and nobody notices.",
    reviewBy = "2027-06-23"
)
class TelemetryBackupRowTest

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.agent

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-queue-stop-01",
    guards = ["SD12-AF-02"],
    statement = "If the queue is frozen or an entry is stopped, then no work starts from the queue and the stopped entry stays stopped, also after a restart.",
    hit = "A frozen queue starts nothing until it is released, and an entry that was stopped at once is stored as failed with who stopped it.",
    miss = "A frozen queue still runs its next entry, or a stopped entry is written back as running or waiting.",
    reviewBy = "2027-06-23"
)
class QueueInterruptTest

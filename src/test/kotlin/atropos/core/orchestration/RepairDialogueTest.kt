/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.orchestration

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-factory-repair-01",
    guards = ["SD12-AF-02", "SD12-RP-06"],
    statement = "If a program fails its check, then a repair changes exactly the lines it names, and a test only after a judge who cannot see the program ruled it wrong.",
    hit = "A long file keeps every line that was not named, and a test that demands something nobody asked for is written again.",
    miss = "A repair cuts a file short, rewrites a test to make itself pass, or lets a test be judged by whoever wants it gone.",
    reviewBy = "2027-06-23"
)
class RepairDialogueTest

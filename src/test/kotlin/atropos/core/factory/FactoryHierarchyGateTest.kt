/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.factory

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-chain-of-command-01",
    guards = ["SD12-AF-02"],
    statement = "If a job is handed down, then each one below works inside the territory of the one above, and nobody outside that chain works there at the same time.",
    hit = "A manager gets a job inside its own director's territory, a stranger at work there stops it, and the territory is free again when the job ends.",
    miss = "A manager collides with its own director, two workers get the same files, or a finished job keeps its territory for ever.",
    reviewBy = "2027-06-23"
)
class FactoryHierarchyGateTest

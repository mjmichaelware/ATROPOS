/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.factory

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-repair-reward-01",
    guards = ["SD12-HV-01"],
    statement = "If a provider is rewarded for a repair, then the step it repaired has passed its check since.",
    hit = "The reward arrives when the repaired step is done, and only once.",
    miss = "A repair is rewarded the moment it is written, also when the same check fails again right after.",
    reviewBy = "2027-06-23"
)
class RepairRewardTest

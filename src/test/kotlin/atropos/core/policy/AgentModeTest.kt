/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.policy

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-plan-only-01",
    guards = ["SD12-AF-08"],
    statement = "If the owner chose plan-only mode, then the policy engine refuses every change and program, and still allows reading.",
    hit = "In plan-only mode a file change, a build and a commit are refused while git status runs; in supervised mode the same change is allowed.",
    miss = "ATROPOS says it only plans and still changes files.",
    reviewBy = "2027-06-23"
)
class AgentModeTest

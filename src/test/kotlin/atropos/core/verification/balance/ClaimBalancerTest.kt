// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.balance

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-claim-balance-01",
    guards = ["SD12-AF-07"],
    statement = "If anything claims an atom is done, then the claim must balance: an existing commit, code changes inside the declared territory and none outside it, every named symbol on an added line of real code, and every named check red at an ancestor and green at the commit.",
    hit = "A claim whose commit, territory diff, named symbols and red-then-green checks all exist is accepted.",
    miss = "A claim with a missing commit, out-of-territory code, a symbol only in a comment, or a green-only check is accepted.",
    reviewBy = "2027-06-20"
)
class ClaimBalancerTest

// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.auditor.range

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-range-audit-01",
    guards = ["SD12-AF-08"],
    statement = "If a commit range is audited, then the engine must judge it by the same rules as the CI gate and report the same errors for every rule both run.",
    hit = "Over a temporary repository's range, the engine reports the hard-cap ratchet, placeholders, comment-only atoms, JUnit 5 imports and unbalanced ledger claims exactly where the gate does, and stays silent on legacy files that did not grow.",
    miss = "The engine passes a range the gate refuses, refuses one it passes, or reports an error on a legacy file that only shrank.",
    reviewBy = "2027-06-20"
)
class RangeAuditTest

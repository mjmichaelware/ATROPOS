/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.bridge

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-record-routes-01",
    guards = ["SD12-AF-02"],
    statement = "If the engine lists evidence, changes, quarantine or precedence, then every row comes from what is stored or in force at that moment.",
    hit = "A stored proof, a changed file, a quarantined proposal and an overridden rule each appear with their own values.",
    miss = "A list is empty although something is stored, or a row is shown that nothing recorded.",
    reviewBy = "2027-06-23"
)
class RecordRoutesTest

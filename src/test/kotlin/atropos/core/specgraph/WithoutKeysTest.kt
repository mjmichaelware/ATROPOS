/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.specgraph

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-without-keys-01",
    guards = ["SD12-AF-02"],
    statement = "If a text holds a real key, then no model sees the key, and a text that only speaks of keys and passwords is shown whole.",
    hit = "The line with the key is covered and all others are unchanged.",
    miss = "A key leaves the machine, or a sentence about passwords is blacked out and cannot be understood.",
    reviewBy = "2027-06-23"
)
class WithoutKeysTest

// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.neurosymbolic

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-heap-measurement-01",
    guards = ["SD7-T-152", "SD12-AF-02"],
    statement = "If the heap is reported as clean, then every number behind that report must have been measured.",
    hit = "A complete clean measurement passes; a leak, too few warm-ups or a missing number does not.",
    miss = "An empty dump passes because missing numbers are filled in with good ones.",
    reviewBy = "2027-06-23"
)
class HeapMeasurementTest

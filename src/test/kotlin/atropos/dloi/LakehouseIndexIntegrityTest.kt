/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.dloi

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-lakehouse-integrity-01",
    guards = ["SD12-RP-06"],
    statement = "If a lakehouse document changes after it was indexed, then DLOI must refuse lookups against it until it is re-indexed, and must never consult docs/source.",
    hit = "An unindexed corpus file is reported, a modified one is rejected with both hashes, ensureIndex repairs the index, and guarded lookups succeed only after repair.",
    miss = "A modified corpus file still answers lookups, a missing corpus passes as verified, or the check reads docs/source.",
    reviewBy = "2027-06-20"
)
class LakehouseIndexIntegrityTest

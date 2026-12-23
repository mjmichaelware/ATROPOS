/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.bridge.projection

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-territory-json-01",
    guards = ["SD12-AF-02"],
    statement = "If the bridge lists a territory, then its expiry, parent and bound worker arrive as the values recorded, and as nothing when none was recorded.",
    hit = "A stored grant with an expiry reads back as that exact moment and that exact parent; one without them reads back as null.",
    miss = "A value arrives wrapped in a second pair of quotes, or a grant without an expiry shows one.",
    reviewBy = "2027-06-23"
)
class TerritoryProjectionTest

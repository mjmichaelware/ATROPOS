/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.datacenter.shipper

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-dataset-history-01",
    guards = ["SD12-AF-02"],
    statement = "If a batch is reported as shipped, then the dataset accepted it and still holds every record it had before.",
    hit = "The batch arrives once as its own file and once at the end of the unchanged history.",
    miss = "The history is replaced because it could not be read, or a refused batch counts as shipped.",
    reviewBy = "2027-06-23"
)
class HuggingFaceShipperTest

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.factory

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-local-delivery-01",
    guards = ["SD12-AF-02"],
    statement = "If an image or a package is delivered, then it holds the files the build produced, sealed with their real hash.",
    hit = "The image can be unpacked by other tools and gives the same digest for the same files.",
    miss = "A placeholder is made for a build that never happened, or a digest covers only a name.",
    reviewBy = "2027-06-23"
)
class LocalDeliveryTest

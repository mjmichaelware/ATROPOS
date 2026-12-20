// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.registry

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-separation-of-powers-01",
    guards = ["SD12-RP-06"],
    statement = "If a component records requirements, judges compliance or acts on proposals, then it must do only that one job and hold no write access to the other two.",
    hit = "The judge reports a tampered store document and a changed atom without writing anything, the registry is read only from the build, and the proposal gate refuses to let a proposal write the registry or the manifest.",
    miss = "The judge passes a store whose text no longer matches its fingerprints, any component writes the registry or manifest, or a proposal targeting them is permitted.",
    reviewBy = "2027-06-20"
)
class SourceAuthorityLawTest

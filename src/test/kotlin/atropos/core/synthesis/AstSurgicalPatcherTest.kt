/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.synthesis

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-surgical-patch-01",
    guards = ["SD12-AF-02"],
    statement = "If one declaration of a file is replaced, then every other character of that file stays as it was.",
    hit = "A function in the middle of a class is exchanged, and what stands before and after it is untouched.",
    miss = "The rest of the file is lost, the wrong one of two equal names is replaced, or a name that is not there is accepted.",
    reviewBy = "2027-06-23"
)
class AstSurgicalPatcherTest

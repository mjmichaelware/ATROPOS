// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.dag

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-build-command-01",
    guards = ["SD12-AF-02"],
    statement = "If the tools of a project fail, then the build and test commands ATROPOS runs for it must fail too, in every language.",
    hit = "Each command exits 0 when its tools succeed and non-zero when they fail, and broken Python does not compile.",
    miss = "A command ends in an echo or a true, so a project that does not build is reported as built.",
    reviewBy = "2027-06-23"
)
class BuildCommandCanFailTest

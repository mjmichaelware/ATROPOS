/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.factory

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-project-check-01",
    guards = ["SD12-AF-02"],
    statement = "If the check of a generated project passes, then at least one of its tests ran and none failed.",
    hit = "A project with a passing test passes; a failing test, no test at all, or a language without a layout does not.",
    miss = "A project without a single test is reported as verified, or the check breaks before it can give its reason.",
    reviewBy = "2027-06-23"
)
class ProjectCheckTest

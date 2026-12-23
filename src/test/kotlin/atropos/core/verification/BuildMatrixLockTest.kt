// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-build-matrix-01",
    guards = ["SD12-AF-02"],
    statement = "If ATROPOS checks a build against its pinned versions, then its own repository must pass and a different Kotlin version must fail.",
    hit = "The real build.gradle.kts of this repository passes the lock and a drifted version is refused by name.",
    miss = "The lock demands a version ATROPOS no longer uses, so no work on ATROPOS itself can ever be completed.",
    reviewBy = "2027-06-23"
)
class BuildMatrixLockTest

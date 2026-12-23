/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-release-download-01",
    guards = ["SD12-AF-02"],
    statement = "If an update is downloaded, then it comes from the repository that built this copy, over GitHub's own addresses and encrypted all the way.",
    hit = "GitHub's redirect to its file store is followed, and a copy built elsewhere asks the repository that built it.",
    miss = "The redirect ends the update, another address or an unencrypted one is followed, or the update asks a repository that does not exist.",
    reviewBy = "2027-06-23"
)
class ReleaseDownloadTest

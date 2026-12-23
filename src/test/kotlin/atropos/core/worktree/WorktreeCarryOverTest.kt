/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.worktree

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-carry-over-01",
    guards = ["SD12-AF-02"],
    statement = "If work is moved between the project and an isolated copy, then the copy holds the project as it is now and only permitted files come back.",
    hit = "Edited, new and deleted files arrive in the copy; a file inside the territory and free of secrets comes back.",
    miss = "The copy silently holds older code, or a file outside the territory or holding a secret reaches the project.",
    reviewBy = "2027-06-23"
)
class WorktreeCarryOverTest

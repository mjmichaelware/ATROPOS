/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.synthesis

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-atom-worker-01",
    guards = ["SD12-AF-02"],
    statement = "If a worker says that a step is done, then the files of that step were written by an author and are on disk.",
    hit = "The file an author sent is in the worktree and is named in the result.",
    miss = "A step counts as done although nobody wrote anything.",
    reviewBy = "2027-06-23"
)
class AtomSynthesisWorkerTest

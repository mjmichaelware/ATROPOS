/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.orchestration

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-test-form-01",
    guards = ["SD12-AF-05"],
    statement = "If a test file cannot work, or holds tests that the project's own check never runs, then that is said before anybody has to argue about it.",
    hit = "The author hears which test is never run and why, and a test that is proven broken is written again without a referee.",
    miss = "A file full of tests counts as tested although none of them ran, or a model has to guess why nothing happened.",
    reviewBy = "2027-06-23"
)
class TestFileCheckTest

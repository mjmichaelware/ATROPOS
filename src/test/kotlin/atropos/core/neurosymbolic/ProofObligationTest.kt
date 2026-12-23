// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.neurosymbolic

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-proof-obligation-01",
    guards = ["SD12-AF-02"],
    statement = "If a contract is reported as proved, then every obligation in the worktree must have been sent to a solver that found no counterexample.",
    hit = "Only a worktree whose obligations all come back unsat is discharged; a counterexample names the obligation it broke.",
    miss = "Hashing source files counts as a proof, an empty worktree is discharged, or a refuted contract passes.",
    reviewBy = "2027-06-23"
)
class ProofObligationTest

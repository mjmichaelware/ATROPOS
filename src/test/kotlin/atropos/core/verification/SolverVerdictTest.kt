// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-solver-verdict-01",
    guards = ["SD12-AF-02", "SD7-T-143"],
    statement = "If no solver decided a question, then the answer must be Unknown and nothing built on it may claim a proof or a new branch.",
    hit = "A missing solver, a rejected line, two verdicts or a commented-out assertion never becomes Sat or Unsat; a real verdict does.",
    miss = "A question nobody answered is reported as satisfiable, proved or covered, or a real solver verdict is thrown away.",
    reviewBy = "2027-06-23"
)
class SolverVerdictTest

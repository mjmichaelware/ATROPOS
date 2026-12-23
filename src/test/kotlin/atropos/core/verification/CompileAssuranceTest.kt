// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-compile-assurance-01",
    guards = ["SD7-T3-012", "SD7-R-054", "SD12-AF-02"],
    statement = "If a compile gate claims a second opinion, then a second compiler or a property fuzz run must actually have given it.",
    hit = "Agreement passes, divergence and failed fuzzing refuse, and a missing second opinion refuses and says it was not run.",
    miss = "One compile passes as two, or a solver timeout is reported as fuzzed when nothing was fuzzed.",
    reviewBy = "2027-06-23"
)
class CompileAssuranceTest

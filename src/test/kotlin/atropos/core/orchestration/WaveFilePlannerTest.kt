/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.orchestration

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-factory-plan-01",
    guards = ["SD12-AF-02"],
    statement = "If a request is broken down into files, then every sentence of it is answered by a file or by a stated reason, and the files can be written in order.",
    hit = "Nothing of the request is lost when it is cut up, and a plan that skips a sentence goes back with the number of that sentence.",
    miss = "A plan is accepted that is silent about part of the request, needs a file nobody writes, or goes round in a circle.",
    reviewBy = "2027-06-23"
)
class WaveFilePlannerTest

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.specgraph

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-foundry-steps-01",
    guards = ["SD12-AF-02"],
    statement = "If the Foundry asks something, then a model gets exactly that question and the Foundry gets exactly that answer; without an answer there is no result.",
    hit = "Answers given before a silence are kept, a second try is made once, and every end without a result names its reason.",
    miss = "A result comes back that no answer stands behind, or the same question is asked for ever.",
    reviewBy = "2027-06-23"
)
class FoundryStepsTest

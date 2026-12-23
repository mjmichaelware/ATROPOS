/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.provider

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-whole-answer-01",
    guards = ["SD12-AF-02"],
    statement = "If an answer does not fit, then it is asked for again with more room until it is whole, and otherwise it is a failure.",
    hit = "A long answer from a local server comes back complete, and one that never ends is refused.",
    miss = "Half of a file is handed on as the whole file, or the start of a long question is lost without a word.",
    reviewBy = "2027-06-23"
)
class WholeAnswerTest

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.provider

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-provider-answer-01",
    guards = ["SD12-AF-02"],
    statement = "If a provider replies, then only the model's own words are read from it, together with whether the model was stopped early.",
    hit = "Every provider's reply gives its text and says when it was cut off.",
    miss = "A reply without an answer is passed on as if the model had said it, or a cut answer counts as finished.",
    reviewBy = "2027-06-23"
)
class ProviderAnswerReaderTest

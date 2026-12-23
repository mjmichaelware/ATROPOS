/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.provider.adapter

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-local-answer-01",
    guards = ["SD12-AF-02"],
    statement = "If a text is handed on as the answer of a provider, then that provider was asked and gave it.",
    hit = "The model on this device is really asked, its failure is a failure, and a provider nobody could ask answers nothing.",
    miss = "A sentence of the program itself is taken for the answer of a model, or a provider that was never asked is called ready.",
    reviewBy = "2027-06-23"
)
class LocalAnswerTest

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.agent

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-selfhost-intent-01",
    guards = ["SD12-AF-07"],
    statement = "If a goal that came from a document says it is done, then every demand of that document was found in what was built.",
    hit = "What is missing becomes the next steps, and it ends when nothing is missing or when a round brought nothing.",
    miss = "A goal is complete because its steps ended, although the document asks for more than was built.",
    reviewBy = "2027-06-23"
)
class SelfHostIntentCheckTest

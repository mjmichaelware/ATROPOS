/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.dag

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-completion-check-01",
    guards = ["SD12-AF-07"],
    statement = "If the graph says that something is done, then a check found it in what was built, and it is open again once it is gone.",
    hit = "Found demands are complete, the others are not, and with nothing read the state is unknown.",
    miss = "An empty graph counts as finished, or a demand stays complete after its code was removed.",
    reviewBy = "2027-06-23"
)
class DocumentCompletionCheckTest

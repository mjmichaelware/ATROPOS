/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.provider

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-local-model-01",
    guards = ["SD12-AF-02"],
    statement = "If the owner names a local model that is installed, then that model is asked.",
    hit = "The named model is asked, and without a name the best installed one is.",
    miss = "Another model is asked although the named one is installed.",
    reviewBy = "2027-06-23"
)
class LocalModelChoiceTest

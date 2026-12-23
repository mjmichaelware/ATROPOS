/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.cli

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-chosen-provider-01",
    guards = ["SD12-AF-02"],
    statement = "If the owner chooses a provider, then that provider is asked first, and another one only after it has failed.",
    hit = "The first question goes to the chosen provider, and when it fails the free ones follow.",
    miss = "The screen names the chosen provider while another one is asked, or a locked paid provider is asked because it was chosen.",
    reviewBy = "2027-06-23"
)
class ChosenProviderTest

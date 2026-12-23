/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.provider

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-provider-keys-01",
    guards = ["SD12-AF-02"],
    statement = "If a provider needs a key, then the list of providers names that key, and routing, status and the start screen follow from whether it is there.",
    hit = "A key that is set makes its own provider usable, a program on this device needs none, and work done in another folder stays there.",
    miss = "A provider is asked for the names of its substitutes, a local-only owner gets no provider at all, or a key of a test ends up in the home folder.",
    reviewBy = "2027-06-23"
)
class ProviderKeysTest

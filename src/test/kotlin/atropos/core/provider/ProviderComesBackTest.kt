/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.provider

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-provider-back-01",
    guards = ["SD12-AF-02"],
    statement = "If a provider failed, then it is left alone for a while and asked again later without a restart.",
    hit = "A provider that failed is passed over at once and is free again when its pause is over, with its failures forgotten.",
    miss = "A provider that failed is hammered without a pause, or a run of several weeks loses every provider it has, one after the other.",
    reviewBy = "2027-06-23"
)
class ProviderComesBackTest

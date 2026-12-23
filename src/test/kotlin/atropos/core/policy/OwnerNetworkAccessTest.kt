/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.policy

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-owner-network-01",
    guards = ["SD12-AF-02"],
    statement = "If a request to a connected service passes the real policy, then the network is switched on, the owner asked, and the address belongs to that service.",
    hit = "With the switch on, GitHub and Sentry are asked through the real gate, and with it off neither is.",
    miss = "The switch changes nothing because a second gate refuses, or it opens an address or a caller it was not meant for.",
    reviewBy = "2027-06-23"
)
class OwnerNetworkAccessTest

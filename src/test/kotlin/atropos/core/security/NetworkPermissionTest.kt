/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.security

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-network-permission-01",
    guards = ["SD12-AF-02"],
    statement = "If the connected services may use the network, then the owner of this installation switched that on at a terminal, and it stays so after a restart.",
    hit = "A person who confirms, with the password if there is one, switches it on, it is still on for the next process, and off works at once.",
    miss = "It is on without anyone asking, a program or a wrong password switches it on, or a damaged record counts as permission.",
    reviewBy = "2027-06-23"
)
class NetworkPermissionTest

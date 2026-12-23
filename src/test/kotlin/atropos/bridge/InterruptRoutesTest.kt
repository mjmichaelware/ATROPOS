/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.bridge

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-interrupt-routes-01",
    guards = ["SD12-AF-02"],
    statement = "If a client stops an entry or freezes the queue, then the answer states what really happened to it.",
    hit = "The id is read from where the web app sends it, the entry is stopped, and the freeze can be read back.",
    miss = "The client is told it worked for an entry that does not exist or was not stopped.",
    reviewBy = "2027-06-23"
)
class InterruptRoutesTest

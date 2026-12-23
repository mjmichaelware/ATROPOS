/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.dag

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-order-01",
    guards = ["SD12-AF-02"],
    statement = "If needs are turned into an order, then as many as possible are kept and nothing ends up waiting for itself.",
    hit = "Only the need that would close a circle is left out, whichever way the text put them.",
    miss = "A circle remains, or needs are dropped only because the text names them in another order.",
    reviewBy = "2027-06-23"
)
class OrderWithoutCirclesTest

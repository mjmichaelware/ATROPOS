/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.bridge.web

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-terminal-mirror-01",
    guards = ["SD12-AF-02"],
    statement = "If a browser on this device watches, then it gets exactly the bytes the terminal shows, and nobody else gets any.",
    hit = "A page from this device receives the output in order; a page from another site is refused and receives nothing.",
    miss = "A foreign web page or another device can read the terminal.",
    reviewBy = "2027-06-23"
)
class TerminalMirrorAccessTest

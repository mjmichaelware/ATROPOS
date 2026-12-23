/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.cli.ui

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-session-windows-01",
    guards = ["SD12-AF-02"],
    statement = "If a window tells the owner something about the session, then it was read from the session, and what nobody measured says so.",
    hit = "Branch, provider, tokens and limits come from this session, every shortcut can be reached, and enter runs the line that is marked.",
    miss = "A window shows an invented version or limit, offers a key that nothing listens for, or runs another command than the marked one.",
    reviewBy = "2027-06-23"
)
class SessionWindowsTest

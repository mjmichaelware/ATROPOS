/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.cli

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-unbuilt-commands-01",
    guards = ["SD12-AF-02"],
    statement = "If nothing is built behind a command, then running it is an error that says nothing was changed.",
    hit = "Each command on the list of unbuilt ones raises an error when it is typed.",
    miss = "A command with nothing behind it reports success.",
    reviewBy = "2027-06-23"
)
class UnbuiltCommandAnswerTest

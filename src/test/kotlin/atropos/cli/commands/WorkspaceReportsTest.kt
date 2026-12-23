/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.cli.commands

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-workspace-reports-01",
    guards = ["SD12-AF-02"],
    statement = "If a command reports on the project, then its answer comes from the files that are there.",
    hit = "Adding a file changes what the map lists, what lint counts and what search finds.",
    miss = "Lint reports no problems without opening a file.",
    reviewBy = "2027-06-23"
)
class WorkspaceReportsTest

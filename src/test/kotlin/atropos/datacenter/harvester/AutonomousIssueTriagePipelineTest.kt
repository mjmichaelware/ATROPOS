/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.datacenter.harvester

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-issue-triage-01",
    guards = ["SD12-HV-05"],
    statement = "If an attempt on an issue is reported, then a solver really worked in a checkout of that project, and the checkout is gone afterwards.",
    hit = "The solver's own outcome is passed on, and only a verified patch becomes a proposal.",
    miss = "Success, a patch or a duration is reported for an attempt that never happened, or checkouts pile up.",
    reviewBy = "2027-06-23"
)
class AutonomousIssueTriagePipelineTest

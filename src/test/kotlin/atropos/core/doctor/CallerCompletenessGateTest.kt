/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.doctor

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-wiring-audit-01",
    guards = ["SD12-AF-03"],
    statement = "If a required class counts as wired, then other production code really uses it.",
    hit = "A class used in another file is wired; one only named in a comment, string, import or its own file is not.",
    miss = "A class nobody calls passes the audit because its name appears somewhere.",
    reviewBy = "2027-06-23"
)
class CallerCompletenessGateTest

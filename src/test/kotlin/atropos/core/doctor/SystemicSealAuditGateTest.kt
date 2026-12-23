/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.doctor

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-systemic-seal-01",
    guards = ["SD12-AF-03"],
    statement = "If the project is sealed as complete, then every required name is declared in its code and used by other code.",
    hit = "A project that declares and uses every name is sealed; one name that is only listed, or that nothing uses, keeps it open.",
    miss = "The seal is given because a list of the names contains the names.",
    reviewBy = "2027-06-23"
)
class SystemicSealAuditGateTest

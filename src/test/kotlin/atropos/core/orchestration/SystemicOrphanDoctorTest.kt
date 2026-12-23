/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.orchestration

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-orphan-wiring-01",
    guards = ["SD12-AF-03", "SD12-AF-02"],
    statement = "If a subsystem is called wired, then code outside it really calls it.",
    hit = "The doctor says wired as soon as another file calls the subsystem, and not wired when only a comment names it.",
    miss = "The doctor calls a subsystem wired because it could be called, although nothing does.",
    reviewBy = "2027-06-23"
)
class SystemicOrphanDoctorTest

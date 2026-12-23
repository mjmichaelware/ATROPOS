/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.verification

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-presentation-isolation-01",
    guards = ["SD12-TT-07"],
    statement = "If a data or execution file imports screen code, then the architecture check reports it.",
    hit = "A Compose, Swing or React import in a core or data folder is reported; the same import in a screen folder is not.",
    miss = "The check exists by name and never looks at a file.",
    reviewBy = "2027-06-23"
)
class PresentationIsolationTest

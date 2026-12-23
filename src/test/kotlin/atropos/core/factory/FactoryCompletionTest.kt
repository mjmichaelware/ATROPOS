/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.factory

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-factory-completion-01",
    guards = ["SD12-AF-07"],
    statement = "If a program is handed over, then it was held against the request, and what is missing was built or is named.",
    hit = "A missing part is added and checked again, and an addition that breaks the program is taken back.",
    miss = "A program is handed over as complete although a part of the request is missing, or a repair leaves it broken.",
    reviewBy = "2027-06-23"
)
class FactoryCompletionTest

// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.formula

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-formula-computed-01",
    guards = ["SD12-AF-04"],
    statement = "If an atom states a formula, then the engine's code must compute it: agree on units, reproduce the spec's worked examples and the Auditor's hidden examples, and let every input move the result.",
    hit = "The composite reward reproduces its worked examples and hidden examples sealed by another role; a constant, a wrong coefficient, a dropped input or mismatched units is refused; hidden examples are revealed only to a different auditor and survive a restart.",
    miss = "A formula written beside a constant, or with a wrong term, passes; hidden examples leak to the implementer or the implementer's own examples count as hidden.",
    reviewBy = "2027-06-20"
)
class FormulaCheckerTest

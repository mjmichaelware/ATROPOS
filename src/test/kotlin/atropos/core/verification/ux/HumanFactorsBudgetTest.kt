package atropos.core.verification.ux

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-ux-budgets-01",
    guards = ["SD12-TT-12"],
    statement = "If a surface responds to a user action, then its contrast must be at least 4.5:1, its clickable targets at least 48 dp, its menus at most 7 items, its response at most 400 ms, and all six continuous answers must be on screen; each budget must be measured on the CLI, web and Android.",
    hit = "Known WCAG pairs give their published ratios, a 4.5:1 boundary is accepted and 4.4:1 refused, a screen missing one answer is reported, a 24dp clickable is flagged, and the repository's three surfaces each produce measurements.",
    miss = "Contrast is computed without gamma correction, a missing answer goes unreported, a small clickable passes, or a surface is silently skipped.",
    reviewBy = "2027-06-19"
)
class HumanFactorsBudgetTest {
}

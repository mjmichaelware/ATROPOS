package atropos.core.verification.signoff

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-independent-signoff-01",
    guards = ["SD12-TT-11"],
    statement = "If an approval is submitted, then it must be refused when the approver is the author, shares the author's role, watched the build, or names no risk without completing the no-risk checklist.",
    hit = "Self-approval, same-role approval, watched-build approval and risk-free rubber stamps are all refused; an independent approval naming a risk passes.",
    miss = "Any of those four dependent approvals is accepted, or an independent approval is refused."
)
class IndependentSignOffTest {
}

package atropos.core.verification.oversight

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-babysitters-01",
    guards = ["SD12-TT-09"],
    statement = "If a node changes, then at least two overseers from other branches that share resources with it must be drawn by a lottery seeded with the commit SHA, their verdicts must stay sealed until all are in, disagreement must draw a third, and a failure citing no charter must go to review rather than be dropped.",
    hit = "Same-branch, same-author, recently paired and non-sharing candidates are excluded; the same SHA always draws the same overseers and a different SHA can draw others; opening before all seats submit throws; a tampered verdict fails its seal; a split panel draws a third; an uncharted failure is kept as a finding.",
    miss = "An overseer from the same branch or with nothing shared is drawn, the draw can be computed without the SHA, a verdict is readable early, or an uncharted failure silently disappears.",
    reviewBy = "2027-06-19"
)
class BabysitterTest {
}

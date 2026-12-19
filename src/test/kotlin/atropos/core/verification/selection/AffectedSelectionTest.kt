package atropos.core.verification.selection

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-affected-selection-01",
    guards = ["SD12-TT-10"],
    statement = "If a commit changes files, then the selection must contain the charted tests of the nodes owning those files, their ancestors' drills and their babysitters, plus a sentinel sample seeded with the commit SHA, and never an uncharted test.",
    hit = "A change under one capability selects that capability's charted tests and the parent drill test, never an uncharted test; the same SHA gives the same sentinels; sentinels are never already selected; escalation covers the sentinel's pillar.",
    miss = "Selection falls back to package directories, an uncharted test is run, sentinels change between runs of one commit, or a sentinel duplicates a selected test.",
    reviewBy = "2027-06-19"
)
class AffectedSelectionTest {
}

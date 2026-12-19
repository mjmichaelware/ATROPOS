package atropos.core.verification.triage

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-test-triage-01",
    guards = ["SD12-TT-03"],
    statement = "If a test is triaged, then an expensive test that never caught a defect must be retired unless it guards a law, a law-guarding test may be deleted only with a replacement, and a kept test must carry a usable charter.",
    hit = "Each input lands on the verdict its rule names, and every verdict is recorded with an ID.",
    miss = "A law-guarding test is retired or deleted without a replacement, or an uncharted test is kept.",
    reviewBy = "2027-06-19"
)
class TestTriageTest {
}

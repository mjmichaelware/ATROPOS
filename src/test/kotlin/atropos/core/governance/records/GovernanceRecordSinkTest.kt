package atropos.core.governance.records

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-governance-sink-01",
    guards = ["SD12-HV-07", "SD12-TT-11"],
    statement = "If shipping a batch of governance records fails, then every record must stay buffered for the next flush; if it succeeds, the buffer must empty.",
    hit = "A failed ship keeps all records; a successful ship clears exactly the shipped records.",
    miss = "Records are dropped on a failed ship, or kept after a successful one."
)
class GovernanceRecordSinkTest {
}

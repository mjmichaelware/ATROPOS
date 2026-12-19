package atropos.core.autonomy

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-single-reward-owner-01",
    guards = ["SD12-AF-09"],
    statement = "If any part of the engine records a reward, then it must go through the one RewardPenaltyStore in atropos.core.autonomy, and queued rows must reach that store's file in the order they were submitted.",
    hit = "Rows written through recordRewardAsync appear in queryByAgent in submission order after shutdown, and the retired dopamine store classes no longer load.",
    miss = "A second reward store class is loadable again, or async rows are lost or reordered.",
    reviewBy = "2027-06-19"
)
class SingleRewardOwnerTest

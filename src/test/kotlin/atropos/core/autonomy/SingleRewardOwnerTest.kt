package atropos.core.autonomy

import atropos.core.verification.charter.Charter
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@Charter(
    id = "CH-single-reward-owner-01",
    guards = ["SD12-AF-09"],
    statement = "If any part of the engine records a reward, then it must go through the one RewardPenaltyStore in atropos.core.autonomy, and queued rows must reach that store's file in the order they were submitted.",
    hit = "Rows written through recordRewardAsync appear in queryByAgent in submission order after shutdown, and the retired dopamine store classes no longer load.",
    miss = "A second reward store class is loadable again, or async rows are lost or reordered.",
    reviewBy = "2027-06-19"
)
class SingleRewardOwnerTest {
    @Test
    fun asyncRowsReachTheOneStoreInSubmissionOrder() {
        val dir = Files.createTempDirectory("reward-owner").toFile()
        val store = RewardPenaltyStore(dir, dir.resolve("rewards.tsv"))
        (1..40).forEach { store.recordRewardAsync("builder", "step-$it", it.toDouble(), "ordered") }
        store.shutdown()
        val rows = store.queryByAgent("builder")
        assertEquals((1..40).map { "step-$it" }, rows.map { it.action })
        assertEquals(820.0, rows.sumOf { it.value })
    }

    @Test
    fun retiredStoresNoLongerLoad() {
        listOf(
            "atropos.dopamine.store.RewardPenaltyStore",
            "atropos.core.dopamine.RewardPenaltyStore",
            "atropos.datacenter.atoms.DataAuditor",
            "atropos.datacenter.atoms.HuggingFaceShipper"
        ).forEach { name ->
            assertNull(runCatching { Class.forName(name) }.getOrNull(), "$name must stay merged into its single owner")
        }
    }
}

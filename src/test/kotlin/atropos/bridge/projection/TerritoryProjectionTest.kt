/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.bridge.projection

import atropos.core.territory.TerritoryService
import atropos.core.territory.TerritoryStore
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.json.JSONObject

@Charter(
    id = "CH-territory-json-01",
    guards = ["SD12-AF-02"],
    statement = "If the bridge lists a territory, then its expiry, parent and bound worker arrive as the values recorded, and as nothing when none was recorded.",
    hit = "A stored grant with an expiry reads back as that exact moment and that exact parent; one without them reads back as null.",
    miss = "A value arrives wrapped in a second pair of quotes, or a grant without an expiry shows one.",
    reviewBy = "2027-06-23"
)
class TerritoryProjectionTest {
    @Test
    fun a_grant_reads_back_as_it_was_recorded() {
        val service = TerritoryService(TerritoryStore(Files.createTempDirectory("territory-json")))
        val open = service.assign("worker-a", "worker", "src/")
        val limited = service.assign("worker-b", "worker", "docs/", parentId = open.id, expiresInMinutes = 5)

        val listed = JSONObject(TerritoryProjection().renderAssignments(service)).getJSONArray("assignments")
        val byId = (0 until listed.length()).map(listed::getJSONObject).associateBy { it.getString("id") }

        val withLimits = byId.getValue(limited.id)
        assertEquals(limited.expiresAt.toString(), withLimits.getString("expiresAt"))
        assertEquals(open.id, withLimits.getString("parentTerritoryId"))

        val withoutLimits = byId.getValue(open.id)
        listOf("expiresAt", "parentTerritoryId", "boundActorIdentity").forEach { name ->
            assertTrue(withoutLimits.isNull(name), name)
        }
    }
}

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.datacenter.storage

import atropos.core.verification.charter.Charter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import org.json.JSONObject

@Charter(
    id = "CH-backup-row-01",
    guards = ["SD12-HV-04"],
    statement = "If a batch is sent to the backup store, then the row is valid JSON that holds every record of the batch.",
    hit = "One record is stored as it is, several become a list in their order, and odd names stay inside their text.",
    miss = "A batch of several records is glued into broken JSON, so the backup refuses it and nobody notices.",
    reviewBy = "2027-06-23"
)
class TelemetryBackupRowTest {
    private fun row(payload: String, trajectory: String = "t-1"): JSONObject {
        val batch = TelemetryStreamBatch("b-1", trajectory, payload.lines().size, payload, "root-1")
        return JSONObject(NeurodevelopmentalTelemetryStreamer.backupRow(batch).toString())
    }

    @Test
    fun one_record_is_stored_as_it_is() {
        val row = row("{\"metric\":\"reward\",\"value\":2}")

        assertEquals("b-1", row.getString("batch_id"))
        assertEquals("root-1", row.getString("merkle_root"))
        assertEquals(2, row.getJSONObject("payload").getInt("value"))
    }

    @Test
    fun several_records_become_a_list_in_their_order() {
        val payload = row("{\"n\":1}\n{\"n\":2}\n\n{\"n\":3}\n").getJSONArray("payload")

        assertEquals(listOf(1, 2, 3), (0 until payload.length()).map { payload.getJSONObject(it).getInt("n") })
    }

    @Test
    fun a_quote_in_a_name_stays_inside_its_text_and_broken_records_are_refused() {
        assertEquals("say \"hi\"", row("{}", trajectory = "say \"hi\"").getString("trajectory_id"))
        assertFails { row("{\"n\":1}\n{\"n\":") }
    }
}

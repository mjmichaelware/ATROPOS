/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.telemetry

import atropos.core.verification.charter.Charter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import org.json.JSONObject

@Charter(
    id = "CH-telemetry-json-01",
    guards = ["SD12-HV-04"],
    statement = "If a record holds quotes, backslashes or line breaks, then its line is still valid JSON that gives the same text back.",
    hit = "A diff with all three survives writing and reading, on a single line.",
    miss = "One line break in a message splits the record and spoils the dataset.",
    reviewBy = "2027-06-23"
)
class TelemetryJsonTest {
    private val awkward = "- val path = \"C:\\\\temp\"\n+ val tab = '\t'\r\n"

    @Test
    fun a_diff_survives_the_way_into_a_record_and_back() {
        val payload = HumanPreferenceDelta(dwellTimeMs = 5, approved = true, diffHunk = awkward, tokenDelta = -3)

        val line = FrontierSweTelemetryRecord.create("instance \"1\"", "lineage", payload, 0.5).canonicalJson()

        assertFalse('\n' in line)
        val read = JSONObject(line)
        assertEquals("instance \"1\"", read.getString("instanceId"))
        assertEquals(awkward, read.getJSONObject("payload").getString("diffHunk"))
    }

    @Test
    fun commands_and_messages_are_kept_as_they_were() {
        val shell = JSONObject(AgenticShellExecution(listOf("echo", awkward), 0, "", "", 1).toJson())
        val compiler = JSONObject(CompilerDiagnosticRecord("E1", "C:\\src\\A.kt", 1, 2, "A", awkward).toJson())

        assertEquals(awkward, shell.getJSONArray("argv").getString(1))
        assertEquals("C:\\src\\A.kt", compiler.getString("filePath"))
        assertEquals(awkward, compiler.getString("message"))
    }
}

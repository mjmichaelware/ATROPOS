/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.config

import atropos.core.memory.MemoryLayerLattice
import atropos.core.verification.charter.Charter
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

@Charter(
    id = "CH-settings-in-use-01",
    guards = ["SD12-AF-02"],
    statement = "If a setting is listed as obeyed, then some engine code reads it, and a setting that code reads is listed.",
    hit = "The list equals the settings that the source asks for, and reading the settings file leaves no change receipt.",
    miss = "A safety setting shows as active while nothing reads it.",
    reviewBy = "2027-06-23"
)
class SettingsInUseTest {
    private val asked = Regex("""\.get\("([A-Za-z_-]+)"\)""")

    @Test
    fun the_settings_called_obeyed_are_the_ones_the_source_reads() {
        val read = File("src/main/kotlin").walkTopDown()
            .filter { it.extension == "kt" && it.name != "AtroposUnifiedConfig.kt" }
            .flatMap { file -> asked.findAll(file.readText()).map { it.groupValues[1] } }
            .filter { it in AtroposUnifiedConfig.ALLOWED_OPTIONS }
            .toSet()

        assertEquals(AtroposUnifiedConfig.OBEYED, read)
    }

    @Test
    fun reading_the_file_takes_its_values_and_leaves_no_receipt() {
        val file = Files.createTempFile("atropos-settings-", ".json").toFile()
        file.writeText("{\n  \"Agent_Mode\": \"plan-only\",\n  \"Verbosity\": \"no-such-level\"\n}\n")
        val before = receipts()

        val config = AtroposUnifiedConfig.load(file)

        assertEquals("plan-only", config.get("Agent_Mode"))
        assertEquals("L2-standard", config.get("Verbosity"))
        assertEquals(before, receipts())
    }

    private fun receipts(): Long =
        MemoryLayerLattice.defaultBaseDirectory().toFile().walkTopDown()
            .filter { it.name == "cas_evidence.jsonl" }.sumOf { it.length() }
}

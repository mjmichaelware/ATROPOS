/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.doctor

import atropos.core.verification.charter.Charter
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-wiring-audit-01",
    guards = ["SD12-AF-03"],
    statement = "If a required class counts as wired, then other production code really uses it.",
    hit = "A class used in another file is wired; one only named in a comment, string, import or its own file is not.",
    miss = "A class nobody calls passes the audit because its name appears somewhere.",
    reviewBy = "2027-06-23"
)
class CallerCompletenessGateTest {
    private val root = Files.createTempDirectory("atropos-wiring-")

    private fun source(name: String, text: String) {
        val folder = Files.createDirectories(root.resolve("src/main/kotlin/a"))
        Files.writeString(folder.resolve(name), text)
    }

    private fun unwired() = CallerCompletenessGate(root).audit().unwiredClasses

    @Test
    fun a_class_used_by_other_code_is_wired() {
        source("QuotaLedger.kt", "package a\nclass QuotaLedger\n")
        source("User.kt", "package a\nval ledger = QuotaLedger()\n")

        assertFalse("QuotaLedger" in unwired())
    }

    @Test
    fun a_name_in_a_comment_string_import_or_its_own_file_is_not_a_use() {
        source("QuotaLedger.kt", "package a\nclass QuotaLedger { val next = QuotaLedger() }\n")
        source(
            "Mentions.kt",
            "package a\nimport a.QuotaLedger\n// QuotaLedger\n/* QuotaLedger */\n" +
                "val one = \"QuotaLedger\"\nval two = \"\"\"\nQuotaLedger\n\"\"\"\n"
        )

        assertTrue("QuotaLedger" in unwired())
    }

    @Test
    fun a_very_long_string_does_not_stop_the_reader() {
        val long = "val text = \"" + "a\\\"b".repeat(20_000) + "\"\nval ledger = QuotaLedger()\n"

        assertEquals(setOf("val", "text", "ledger", "QuotaLedger"), KotlinCodeWords.of(long).used)
    }
}

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.doctor

import atropos.core.verification.charter.Charter
import java.nio.file.Files
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-systemic-seal-01",
    guards = ["SD12-AF-03"],
    statement = "If the project is sealed as complete, then every required name is declared in its code and used by other code.",
    hit = "A project that declares and uses every name is sealed; one name that is only listed, or that nothing uses, keeps it open.",
    miss = "The seal is given because a list of the names contains the names.",
    reviewBy = "2027-06-23"
)
class SystemicSealAuditGateTest {
    private val root = Files.createTempDirectory("atropos-seal-")
    private val folder = Files.createDirectories(root.resolve("src/main/kotlin/a"))
    private val names = SystemicSealAuditGate.REQUIRED_DOCUMENT_5_SYMBOLS

    @BeforeTest
    fun a_project_that_declares_and_uses_every_name() {
        names.forEach { Files.writeString(folder.resolve("$it.kt"), "package a\nclass $it\n") }
        Files.writeString(folder.resolve("Uses.kt"), "package a\n" + names.joinToString("") { "val use$it = $it()\n" })
    }

    @Test
    fun a_project_that_uses_every_name_is_sealed() {
        val report = SystemicSealAuditGate(root).auditAllDocuments()

        assertTrue(report.sealed, "$report")
        assertEquals(SystemicSealAuditGate.SEALED_STATUS, report.sealStatus)
    }

    @Test
    fun a_name_that_is_only_mentioned_is_missing() {
        val gone = names.first()
        Files.writeString(folder.resolve("$gone.kt"), "package a\n// class $gone\nval text = \"class $gone\"\n")

        val report = SystemicSealAuditGate(root).auditAllDocuments()

        assertFalse(report.sealed)
        assertEquals(listOf(gone), report.missingSymbols)
    }

    @Test
    fun a_name_that_only_the_audits_list_is_used_by_nothing() {
        val idle = names.last()
        Files.writeString(folder.resolve("Uses.kt"), "package a\n" + names.dropLast(1).joinToString("") { "val use$it = $it()\n" })
        Files.writeString(folder.resolve("SystemicSealAuditGate.kt"), "package a\nval all = listOf($idle())\n")

        val report = SystemicSealAuditGate(root).auditAllDocuments()

        assertFalse(report.sealed)
        assertEquals(listOf(idle), report.unwiredSymbols)
        assertFalse(SystemicSealAuditGate(root).verifySeal())
    }
}

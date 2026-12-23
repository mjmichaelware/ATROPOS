/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.security

import atropos.cli.NetworkCommandHandler
import atropos.cli.input.AtDevice
import atropos.core.verification.charter.Charter
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@Charter(
    id = "CH-network-permission-01",
    guards = ["SD12-AF-02"],
    statement = "If the connected services may use the network, then the owner of this installation switched that on at a terminal, and it stays so after a restart.",
    hit = "A person who confirms, with the password if there is one, switches it on, it is still on for the next process, and off works at once.",
    miss = "It is on without anyone asking, a program or a wrong password switches it on, or a damaged record counts as permission.",
    reviewBy = "2027-06-23"
)
class NetworkPermissionTest {
    private val home: Path = Files.createTempDirectory("network-permission")
    private val said = mutableListOf<String>()

    @AfterTest
    fun reset() = SecretSinkMatrix.resetDefaults()

    private fun allowed() = SecretSinkMatrix.isEgressPermitted(SecretSinkKind.EGRESS_URL)

    private inner class Typing(private val answer: String?) : OwnerTerminal {
        override fun line(prompt: String): String? = answer.also { said += prompt }
        override fun hidden(prompt: String): CharArray? = answer?.toCharArray().also { said += "hidden: $prompt" }
    }

    @Test
    fun a_new_installation_asks_nobody_and_allows_nothing() {
        assertFalse(NetworkPermission(home).enforce())
        assertFalse(allowed())
        assertEquals(emptyList(), Files.list(home).use { it.toList() }, "looking at the switch must leave no trace")
    }

    @Test
    fun what_the_owner_confirmed_still_holds_for_the_next_process() {
        assertTrue(NetworkPermission(home).switchOn(Typing("yes")).on)
        assertTrue(allowed())
        assertContains(said.single(), "GitHub, Sentry")

        SecretSinkMatrix.resetDefaults()
        assertTrue(NetworkPermission(home).enforce())
        assertTrue(allowed())

        assertFalse(NetworkPermission(home).switchOff().on)
        assertFalse(allowed())
        assertFalse(NetworkPermission(home).enforce())
    }

    @Test
    fun nobody_at_a_terminal_and_anything_but_yes_leave_it_off() {
        assertFalse(NetworkPermission(home).switchOn(null).on)
        for (answer in listOf(null, "", "no", "y", "yes please")) {
            assertFalse(NetworkPermission(home).switchOn(Typing(answer)).on, "'$answer'")
        }
        assertFalse(NetworkPermission(home).isOn())
        assertFalse(allowed())
    }

    @Test
    fun where_there_is_an_owner_password_only_that_password_counts() {
        val password = "a long enough password"
        writeOwnerPassword(password)

        assertFalse(NetworkPermission(home).switchOn(Typing("yes")).on)
        assertFalse(NetworkPermission(home).switchOn(Typing(null)).on)
        assertTrue(said.all { it.startsWith("hidden: ") }, "a password is never shown")
        assertTrue(NetworkPermission(home).switchOn(Typing(password)).on)
    }

    @Test
    fun a_password_that_cannot_be_read_does_not_open_the_easier_way() {
        writeOwnerPassword("a long enough password")
        val record = home.resolve("secrets").toFile().listFiles().orEmpty().single { "phase20-owner-auth" in it.name }
        record.writeBytes(record.readBytes().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() })

        assertFalse(NetworkPermission(home).switchOn(Typing("yes")).on)
        assertFalse(NetworkPermission(home).switchOn(Typing("a long enough password")).on)
    }

    @Test
    fun a_record_that_was_damaged_cut_short_or_written_by_hand_is_no_permission() {
        NetworkPermission(home).switchOn(Typing("yes"))
        val record = Files.list(home.resolve("permissions")).use { files ->
            files.toList().single { "CONNECTED_SERVICES" in it.fileName.toString() }
        }
        val good = Files.readAllBytes(record)
        val damaged = good.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }
        for (bytes in listOf(damaged, good.copyOf(good.size / 2), "on".toByteArray(), ByteArray(0))) {
            Files.write(record, bytes)
            assertFalse(NetworkPermission(home).enforce())
            assertFalse(allowed())
        }
        Files.write(record, good)
        assertTrue(NetworkPermission(home).enforce())
    }

    @Test
    fun the_terminal_command_says_what_it_did_and_a_program_gets_no_yes_in() {
        fun run(vararg words: String, terminal: OwnerTerminal? = null) =
            NetworkCommandHandler.inTerminal(words.toList(), NetworkPermission(home), { terminal }, { said += it })

        assertEquals(1, run("on"))
        assertContains(said.last(), "typed by you, in a terminal")
        assertEquals(0, run("on", terminal = Typing("yes")))
        said.clear()
        assertEquals(0, run())
        assertEquals("connected services: on", said.first())
        assertEquals(0, run("off"))
        assertFalse(allowed())
        assertEquals(2, run("of"))
    }

    @Test
    fun what_is_typed_or_pasted_is_read_whole_and_the_terminal_is_shown_again() {
        var hidden = false
        fun at(keys: String) = AtDevice(ByteArrayInputStream(keys.toByteArray()), ByteArrayOutputStream(), { hidden = true; true }, { hidden = false })

        assertEquals("yes", at("yex\u007fs\n").line("?"))
        assertContentEquals("påss word".toCharArray(), at("\u001b[200~påss word\u001b[201~\r").hidden("?"))
        assertFalse(hidden)
        assertNull(at("ye\u0003s\n").line("?"), "broken off")
        assertNull(at("yes").line("?"), "the terminal went away before it was confirmed")
        assertNull(AtDevice(ByteArrayInputStream("secret\n".toByteArray()), ByteArrayOutputStream(), { false }, {}).hidden("?"))
    }

    /** The way Phase20Authorization keeps it: rounds, length, salt and hash. */
    private fun writeOwnerPassword(password: String) {
        val salt = ByteArray(16) { it.toByte() }
        val hash = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(javax.crypto.spec.PBEKeySpec(password.toCharArray(), salt, 1_000, 256)).encoded
        fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
        TokenIsolationVault(home.resolve("secrets")).writeSecret("phase20-owner-auth", "1000:256:${hex(salt)}:${hex(hash)}")
    }
}

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.security

import atropos.core.verification.charter.Charter
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

@Charter(
    id = "CH-credential-notice-01",
    guards = ["SD12-AF-02"],
    statement = "If ATROPOS says at its start which keys it has, then it names keys and nothing else, and does not ask for one where none is needed.",
    hit = "Settings are not listed as keys, and without any key the notice says that a local model works without one.",
    miss = "Somebody with a working local model reads that nothing is set up, or a folder name is announced as a loaded key.",
    reviewBy = "2027-06-23"
)
class CredentialNoticeTest {
    private fun notice(vararg environment: Pair<String, String>): String =
        CredentialBootstrap.notice(CredentialVault(Files.createTempDirectory("notice-").resolve("credentials"), mapOf(*environment)))

    @Test
    fun `without a key it says that a local model needs none`() {
        assertContains(notice(), "A local model (Ollama) works without one")
        val settingsOnly = notice("ATROPOS_HOME" to "/somewhere", "GROQ_API_KEY" to "your-api-key")
        assertContains(settingsOnly, "No API keys stored")
        assertFalse("ATROPOS_HOME" in settingsOnly)
    }

    @Test
    fun `it names the keys and never their values`() {
        assertEquals("API keys found: GROQ_API_KEY, HF_TOKEN", notice("HF_TOKEN" to "secret-b", "ATROPOS_HOME" to "/somewhere", "GROQ_API_KEY" to "secret-a"))
    }
}

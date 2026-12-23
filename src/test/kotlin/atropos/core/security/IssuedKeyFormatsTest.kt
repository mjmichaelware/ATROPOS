/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.security

import atropos.core.verification.charter.Charter
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@Charter(
    id = "CH-issued-keys-01",
    guards = ["SD12-AF-02"],
    statement = "If a text holds a key that a real service issued, then its kind is named; ordinary code and keys made to be public pass.",
    hit = "Every known key format is found, also inside a JSON file, and minified code raises no alarm.",
    miss = "A real key is published, or a normal website cannot be deployed because of a false alarm.",
    reviewBy = "2027-06-23"
)
class IssuedKeyFormatsTest {
    @Test
    fun a_real_key_is_found_wherever_it_stands() {
        val keys = listOf(
            "ghp_" + "a1B2".repeat(9), "github_pat_" + "a1B2_".repeat(13), "glpat-" + "a1B2c".repeat(4), "hf_" + "aB1".repeat(11),
            "AKIA" + "A1B2".repeat(4), "xoxb-" + "1234567890-" + "aB1".repeat(5), "sk_" + "live_" + "a1B2".repeat(6),
            "sk-" + "a1B2".repeat(12), "sk-proj-" + "a1B2_".repeat(12), "sb_secret_" + "a1B2".repeat(6),
            "-----BEGIN PRIVATE " + "KEY-----\nMIIEvQIBADANBgkqhkiG",
            "{\"private_key\":\"-----BEGIN PRIVATE " + "KEY-----\\nMIIEvQIBADANBgkqhkiG\"}",
            token("""{"role":"service_role","exp":2108265948}"""), token("""{"sub":"1","exp":2108265948}""")
        )
        for (key in keys) assertNotNull(IssuedKeyFormats.find("const k=\"$key\";"), key.take(12))
    }

    @Test
    fun ordinary_code_and_public_keys_pass() {
        val harmless = listOf(
            "const key = someLongVariableNameHere; token: refreshTokenProvider; password: \"password-field\"",
            "Authorization: `Bearer ${'$'}{session.accessToken}`",
            "<div class=\"sk-loading-spinner-with-a-very-long-descriptive-class-name\">",
            "if (line.startsWith(\"-----BEGIN PRIVATE " + "KEY-----\")) parse()",
            token("""{"role":"anon","exp":2108265948}"""), token("""{"example":true}""")
        )
        for (text in harmless) assertNull(IssuedKeyFormats.find(text), text)
    }

    @Test
    fun the_answer_names_the_kind_and_never_the_key() {
        assertEquals("GitHub token", IssuedKeyFormats.find("ghp_" + "a1B2".repeat(9)))
    }

    private fun token(claims: String): String {
        fun part(text: String) = Base64.getUrlEncoder().withoutPadding().encodeToString(text.toByteArray())
        return listOf(part("""{"alg":"HS256","typ":"JWT"}"""), part(claims), part("not a real signature")).joinToString(".")
    }
}

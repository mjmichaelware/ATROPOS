/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.security

import java.util.Base64
import org.json.JSONObject

/**
 * Recognises keys by the fixed form their service gives them, which ordinary code does not have.
 *
 * It is for places where a false alarm stops real work. Keys made to be public pass: Supabase's
 * anonymous key is a token too, and every web page that uses it carries it.
 */
object IssuedKeyFormats {
    private val formats = mapOf(
        "private key" to Regex("-----BEGIN [A-Z ]{0,20}PRIVATE KEY-----(?:\\s|\\\\n)+[A-Za-z0-9+/=]{16}"),
        "GitHub token" to Regex("\\b(?:gh[pousr]_[A-Za-z0-9]{36}|github_pat_[A-Za-z0-9_]{60})"),
        "GitLab token" to Regex("\\bglpat-[A-Za-z0-9_-]{20}"),
        "Hugging Face token" to Regex("\\bhf_[A-Za-z0-9]{30}"),
        "AWS key" to Regex("\\b(?:AKIA|ASIA)[A-Z0-9]{16}\\b"),
        "Slack token" to Regex("\\bxox[abeprs]-[0-9]{8,}-[A-Za-z0-9-]{10}"),
        "Stripe key" to Regex("\\b[rs]k_live_[A-Za-z0-9]{20}"),
        "model provider key" to Regex("\\bsk-(?=[A-Za-z_-]{0,60}[0-9])(?:[a-z0-9]{2,10}-)?[A-Za-z0-9_-]{40}"),
        "Supabase secret key" to Regex("\\bsb_secret_[A-Za-z0-9_-]{20}")
    )
    private val TOKEN = Regex("\\beyJ[A-Za-z0-9_-]{8,}\\.(eyJ[A-Za-z0-9_-]{8,})\\.[A-Za-z0-9_-]{16,}")

    /** What kind of key [text] holds, or null. The key itself is never returned. */
    fun find(text: String): String? =
        formats.entries.firstOrNull { (_, format) -> format.containsMatchIn(text) }?.key
            ?: TOKEN.findAll(text).firstNotNullOfOrNull { privateToken(it.groupValues[1]) }

    private fun privateToken(payload: String): String? {
        val claims = runCatching { JSONObject(String(Base64.getUrlDecoder().decode(payload))) }.getOrNull() ?: return null
        val role = claims.optString("role")
        return if (claims.has("exp") && role != "anon") "signed token${if (role.isBlank()) "" else " (role $role)"}" else null
    }
}

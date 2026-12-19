// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.doctor.reachability

/** Languages whose production files are checked for reachability. */
enum class SourceLanguage { KOTLIN, TYPESCRIPT, PYTHON }

/**
 * SD12-AF-03. One production file as the call graph sees it: what it declares, what it imports,
 * and its executable text with comments and string contents removed, so a name that appears
 * only in a comment or a string never counts as a call.
 */
data class SourceUnit(
    val path: String,
    val language: SourceLanguage,
    val module: String,
    val imports: List<String>,
    val declared: Set<String>,
    val code: String
)

/** Removes comments and the contents of string literals, keeping line structure. */
object CodeMask {
    fun mask(source: String, hashComments: Boolean = false): String {
        val out = StringBuilder(source.length)
        var i = 0
        var quote: Char? = null
        var triple = false
        while (i < source.length) {
            val c = source[i]
            val next = source.getOrNull(i + 1)
            when {
                quote != null -> {
                    if (triple && source.startsWith("$quote$quote$quote", i)) { out.append("$quote$quote$quote"); i += 3; quote = null; continue }
                    if (!triple && c == '\\') { i += 2; continue }
                    if (!triple && c == quote) { out.append(c); quote = null }
                    else if (c == '\n') { out.append('\n'); if (!triple) quote = null }
                    i++
                }
                c == '/' && next == '/' && !hashComments -> { while (i < source.length && source[i] != '\n') i++ }
                c == '#' && hashComments -> { while (i < source.length && source[i] != '\n') i++ }
                c == '/' && next == '*' && !hashComments -> {
                    val end = source.indexOf("*/", i + 2).let { if (it < 0) source.length else it + 2 }
                    source.substring(i, end).forEach { if (it == '\n') out.append('\n') }
                    i = end
                }
                c == '"' || c == '\'' || c == '`' -> {
                    triple = source.startsWith("$c$c$c", i)
                    quote = c
                    out.append(if (triple) "$c$c$c" else "$c")
                    i += if (triple) 3 else 1
                }
                else -> { out.append(c); i++ }
            }
        }
        return out.toString()
    }
}

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.doctor

/** The names a Kotlin file really uses: not in comments, strings or imports, and not where it declares them. */
class KotlinCodeWords private constructor(val used: Set<String>) {
    companion object {
        /** Unrolled on purpose: the short form recurses once per character and overflows on long strings. */
        private val IGNORED = Regex(
            "\"\"\"[\\s\\S]*?\"\"\"" +
                "|\"[^\"\\\\\\n]*+(?:\\\\.[^\"\\\\\\n]*+)*+\"" +
                "|'(?:\\\\.[^'\\n]{0,4}|[^'\\\\\\n])'" +
                "|//[^\\n]*|/\\*[\\s\\S]*?\\*/"
        )
        private val HEADER = Regex("""^\s*(?:import|package)\s.*$""", RegexOption.MULTILINE)
        private val DECLARATION = Regex("""\b(?:class|interface|object|typealias)\s+[A-Za-z_]\w*""")
        private val WORD = Regex("""[A-Za-z_]\w*""")

        fun of(source: String): KotlinCodeWords {
            val code = source.replace(IGNORED, " ").replace(HEADER, " ").replace(DECLARATION, " ")
            return KotlinCodeWords(WORD.findAll(code).map { it.value }.toSet())
        }
    }
}

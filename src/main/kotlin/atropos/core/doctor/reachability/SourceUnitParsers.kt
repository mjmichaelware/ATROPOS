// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.doctor.reachability

/** Turns source text into a [SourceUnit] per language; declarations are top-level only. */
object SourceUnitParsers {
    private val KT_PACKAGE = Regex("""^package\s+([\w.]+)""", RegexOption.MULTILINE)
    private val KT_IMPORT = Regex("""^import\s+([\w.*]+)""", RegexOption.MULTILINE)
    private val KT_DECL = Regex(
        """^(?:@\w+(?:\([^)]*\))?\s*)*(?:(?:public|internal|private|sealed|abstract|open|data|value|annotation|inline|enum|fun|const|lateinit|suspend|expect|actual|operator|infix|tailrec)\s+)*""" +
            """(?:class|object|interface|fun|val|var|typealias)\s+(?:<[^>]*>\s*)?(?:[\w.<>?, ]+\.)?`?(\w+)`?""",
        RegexOption.MULTILINE
    )
    private val TS_IMPORT = Regex("""(?:import|export)\s[^;]*?from\s+['"]([^'"]+)['"]|import\(\s*['"]([^'"]+)['"]\s*\)|^import\s+['"]([^'"]+)['"]""", RegexOption.MULTILINE)
    private val TS_DECL = Regex("""^export\s+(?:default\s+)?(?:async\s+)?(?:function\*?|const|let|class|interface|type|enum)\s+(\w+)""", RegexOption.MULTILINE)
    private val PY_FROM = Regex("""^\s*from\s+([\w.]+)\s+import\s+(\([^)]*\)|[^\n#]+)""", RegexOption.MULTILINE)
    private val PY_IMPORT = Regex("""^\s*import\s+([\w.]+)""", RegexOption.MULTILINE)
    private val PY_DECL = Regex("""^(?:def|class|async\s+def)\s+(\w+)|^(\w+)\s*=""", RegexOption.MULTILINE)

    fun kotlin(path: String, text: String): SourceUnit {
        val code = CodeMask.mask(text)
        return SourceUnit(path, SourceLanguage.KOTLIN, KT_PACKAGE.find(text)?.groupValues?.get(1).orEmpty(),
            KT_IMPORT.findAll(text).map { it.groupValues[1] }.toList(),
            KT_DECL.findAll(code).map { it.groupValues[1] }.filter { it.isNotEmpty() }.toSet(), code)
    }

    fun typescript(path: String, text: String): SourceUnit = SourceUnit(path, SourceLanguage.TYPESCRIPT, path,
        TS_IMPORT.findAll(text).map { m -> m.groupValues.drop(1).first { it.isNotEmpty() } }.toList(),
        TS_DECL.findAll(text).map { it.groupValues[1] }.toSet(), CodeMask.mask(text))

    fun python(path: String, module: String, text: String): SourceUnit = SourceUnit(path, SourceLanguage.PYTHON, module,
        PY_IMPORT.findAll(text).map { it.groupValues[1] }.toList() + PY_FROM.findAll(text).flatMap { m ->
            val from = m.groupValues[1]
            val names = m.groupValues[2].trim('(', ')', ' ').split(',').map { it.trim().substringBefore(' ') }
                .filter { it.isNotEmpty() && it != "*" }
            listOf(from) + names.map { if (from.endsWith(".")) from + it else "$from.$it" }
        }.toList(),
        PY_DECL.findAll(text).map { m -> m.groupValues.drop(1).first { it.isNotEmpty() } }.toSet(), CodeMask.mask(text, hashComments = true))
}

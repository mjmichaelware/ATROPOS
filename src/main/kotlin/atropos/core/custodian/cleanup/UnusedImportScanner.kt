// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.custodian.cleanup

import atropos.core.doctor.reachability.CodeMask
import atropos.core.doctor.reachability.SourceLanguage
import atropos.core.verification.sham.KotlinFunctions

/** One name brought in by an import statement; [local] is the name the file uses (alias or last segment). */
data class ImportedName(val original: String, val local: String, val used: Boolean, val aliased: Boolean = original != local)

/** One import statement: its 1-based line span and the names it imports. */
data class ImportStatement(
    val language: SourceLanguage,
    val firstLine: Int,
    val lastLine: Int,
    val module: String,
    val names: List<ImportedName>,
    val typeOnly: Boolean = false
) {
    val unused: List<ImportedName> get() = names.filter { !it.used }
}

/**
 * SD12-AF-06. Finds import statements whose names the file never uses. Usage is read from the
 * file with comments, string contents and the import lines themselves removed, so a name that
 * appears only in a comment or another import never counts. Conservative where the language uses
 * a name without writing it: Kotlin operator and delegate functions, KDoc links, TypeScript
 * template expressions, Python `__all__`, and re-export modules (`__init__.py`) are never flagged.
 */
object UnusedImportScanner {
    private val KT_IMPORT = Regex("""^\s*import\s+([\w.`]+)(?:\s+as\s+(\w+))?\s*;?\s*$""")
    private val TS_IMPORT = Regex("""(?ms)^\s*import\s+(type\s+)?([^;'"]*?)\s+from\s+['"]([^'"]+)['"]\s*;?""")
    private val PY_IMPORT = Regex("""^\s*import\s+(.+)$""")
    private val PY_FROM = Regex("""(?ms)^\s*from\s+([\w.]+)\s+import\s+(\([^)]*\)|[^\n]+)""")
    private val KOTLIN_IMPLICIT = setOf(
        "plus", "minus", "times", "div", "rem", "mod", "rangeTo", "rangeUntil", "contains", "get", "set", "invoke",
        "iterator", "next", "hasNext", "compareTo", "equals", "inc", "dec", "not", "unaryPlus", "unaryMinus",
        "plusAssign", "minusAssign", "timesAssign", "divAssign", "remAssign", "getValue", "setValue", "provideDelegate"
    ) + (1..9).map { "component$it" }
    private val TS_ALWAYS_KEEP = setOf("React")
    private const val PLAIN = "\u0000plain"

    /**
     * [pythonReexports] holds (module basename, name) for every `from <...module> import name` in
     * the repository: a module that imports a name only to hand it on is not using it, but its
     * importers are, so that name is never flagged.
     */
    fun scan(path: String, text: String, pythonReexports: Set<Pair<String, String>> = emptySet()): List<ImportStatement> = when {
        path.endsWith(".kt") || path.endsWith(".kts") -> kotlin(text)
        path.endsWith(".ts") || path.endsWith(".tsx") -> typescript(text)
        path.endsWith(".py") && !path.endsWith("__init__.py") -> python(text, path.substringAfterLast('/').removeSuffix(".py"), pythonReexports)
        else -> emptyList()
    }

    /** The (module basename, name) pairs [scan] needs, read from Python sources. */
    fun pythonReexports(sources: Sequence<String>): Set<Pair<String, String>> = sources.flatMap { text ->
        PY_FROM.findAll(text).flatMap { m ->
            val base = m.groupValues[1].substringAfterLast('.')
            m.groupValues[2].trim('(', ')', ' ', '\n').substringBefore('#').split(',').map { it.trim() }.filter { it.isNotEmpty() }
                .map { base to it.substringBefore(" as ").trim() }
        }
    }.toSet()

    fun kotlin(text: String): List<ImportStatement> {
        val lines = text.lines()
        val code = CodeMask.mask(text).lines()
        val found = lines.mapIndexedNotNull { i, line ->
            if (code.getOrNull(i)?.trimStart()?.startsWith("import") != true) return@mapIndexedNotNull null
            val m = KT_IMPORT.find(line) ?: return@mapIndexedNotNull null
            val path = m.groupValues[1].replace("`", "")
            if (path.endsWith("*")) return@mapIndexedNotNull null
            Triple(i + 1, path, m.groupValues[2].ifEmpty { path.substringAfterLast('.') })
        }
        val body = usageText(CodeMask.mask(text), found.map { it.first..it.first })
        return found.map { (line, path, local) ->
            val used = local in KOTLIN_IMPLICIT || mentions(body, local) || Regex("""\[${Regex.escape(local)}[\].]""").containsMatchIn(text)
            ImportStatement(SourceLanguage.KOTLIN, line, line, path.substringBeforeLast('.'), listOf(ImportedName(path.substringAfterLast('.'), local, used)))
        }
    }

    fun typescript(text: String): List<ImportStatement> {
        val masked = CodeMask.mask(text)
        val aligned = KotlinFunctions.mask(text).first
        val statements = TS_IMPORT.findAll(text).filter { aligned.substring(it.range.first, it.range.last + 1).trimStart().startsWith("import") }.map { m ->
            val first = lineOf(text, m.range.first + m.value.indexOfFirst { !it.isWhitespace() })
            Triple(m, first, lineOf(text, m.range.last))
        }.toList()
        val body = usageText(masked, statements.map { it.second..it.third })
        val templates = Regex("""\$\{([^}]*)\}""").findAll(text).joinToString(" ") { it.groupValues[1] }
        return statements.map { (m, first, last) ->
            val names = tsNames(m.groupValues[2]).map { (original, local) ->
                ImportedName(original, local, local in TS_ALWAYS_KEEP || mentions(body, local) || mentions(templates, local))
            }
            ImportStatement(SourceLanguage.TYPESCRIPT, first, last, m.groupValues[3], names, typeOnly = m.groupValues[1].isNotBlank())
        }.filter { it.names.isNotEmpty() }
    }

    fun python(text: String, module: String = "", reexports: Set<Pair<String, String>> = emptySet()): List<ImportStatement> {
        val statements = mutableListOf<Triple<Int, Int, Pair<String, List<Pair<String, String>>>>>()
        val lines = text.lines()
        val code = CodeMask.mask(text, hashComments = true)
        val codeLines = code.lines()
        lines.forEachIndexed { i, line ->
            if (codeLines.getOrNull(i)?.startsWith("import") != true) return@forEachIndexed
            PY_IMPORT.find(line)?.let { m ->
                val names = m.groupValues[1].substringBefore('#').split(',').map { it.trim() }.filter { it.isNotEmpty() }.map { part ->
                    val module = part.substringBefore(" as ").trim()
                    val alias = part.substringAfter(" as ", "").trim()
                    module to (if (alias.isEmpty()) "${module.substringBefore('.')}$PLAIN" else alias)
                }
                statements += Triple(i + 1, i + 1, "" to names)
            }
        }
        PY_FROM.findAll(text).forEach { m ->
            val first = lineOf(text, m.range.first + m.value.indexOfFirst { !it.isWhitespace() })
            if (codeLines.getOrNull(first - 1)?.startsWith("from") != true) return@forEach
            val module = m.groupValues[1]
            if (module == "__future__") return@forEach
            val names = m.groupValues[2].trim('(', ')', ' ', '\n').substringBefore('#').split(',')
                .map { it.trim() }.filter { it.isNotEmpty() && it != "*" }
                .map { part -> part.substringBefore(" as ").trim() to part.substringAfter(" as ", "").trim().ifEmpty { part.substringBefore(" as ").trim() } }
            if (names.isNotEmpty()) statements += Triple(first, lineOf(text, m.range.last), module to names)
        }
        val body = usageText(code, statements.map { it.first..it.second })
        val exported = Regex("""(?s)__all__\s*=\s*[\[(](.*?)[\])]""").find(text)?.groupValues?.get(1).orEmpty()
        return statements.sortedBy { it.first }.map { (first, last, spec) ->
            ImportStatement(SourceLanguage.PYTHON, first, last, spec.first, spec.second.map { (original, marked) ->
                val plain = marked.endsWith(PLAIN)
                val local = marked.removeSuffix(PLAIN)
                val used = mentions(body, local) || Regex("""['"]${Regex.escape(local)}['"]""").containsMatchIn(exported) ||
                    (module to original) in reexports
                ImportedName(original, local, used,
                    aliased = !plain && original != local)
            })
        }
    }

    private fun tsNames(clause: String): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        val braces = Regex("""\{([^}]*)\}""").find(clause)
        braces?.groupValues?.get(1)?.split(',')?.map { it.trim().removePrefix("type ").trim() }?.filter { it.isNotEmpty() }?.forEach { spec ->
            val original = spec.substringBefore(" as ").trim()
            out += original to spec.substringAfter(" as ", "").trim().ifEmpty { original }
        }
        val outside = (if (braces != null) clause.removeRange(braces.range) else clause).split(',').map { it.trim() }.filter { it.isNotEmpty() }
        outside.forEach { spec ->
            if (spec.startsWith("*")) out += "*" to spec.substringAfter(" as ").trim() else out += "default" to spec
        }
        return out
    }

    private fun usageText(masked: String, spans: List<IntRange>): String {
        val skip = spans.flatMap { it.toList() }.toSet()
        return masked.lines().filterIndexed { i, _ -> (i + 1) !in skip }.joinToString("\n")
    }

    private fun mentions(text: String, name: String) = Regex("""(?<![\w$])${Regex.escape(name)}(?![\w$])""").containsMatchIn(text)

    private fun lineOf(text: String, offset: Int) = text.substring(0, offset.coerceIn(0, text.length)).count { it == '\n' } + 1
}

// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.custodian.cleanup

import atropos.core.doctor.reachability.CodeMask
import atropos.core.doctor.reachability.SourceUnitParsers

/** A top-level declaration other files could use but none does. */
data class UnusedExport(val path: String, val name: String)

/**
 * SD12-AF-06. Public top-level declarations (Kotlin), `export`ed names (TypeScript) and module-level
 * definitions (Python) that no other file mentions. Reported, never auto-deleted: an export can be
 * reached by a framework convention, reflection or another repository, so removal needs the owner
 * of the file. Whole unreferenced files are SD12-AF-03's job; this finds dead names inside live files.
 */
object UnusedExportScanner {
    private val IDENT = Regex("""[A-Za-z_$][\w$]*""")
    private val NEXT_CONVENTIONS = Regex("""(^|/)(page|layout|route|loading|error|not-found|template|default|middleware|global-error)\.(tsx?|jsx?)$""")
    private val NEVER = setOf("main", "default", "metadata", "generateMetadata", "generateStaticParams", "revalidate", "dynamic", "runtime", "config")

    /** [sources] maps repository-relative path to text, for every file the scan should consider. */
    fun scan(sources: Map<String, String>): List<UnusedExport> {
        val declared = sources.mapNotNull { (path, text) -> declarations(path, text)?.let { path to it } }.toMap()
        val mentionedIn = HashMap<String, MutableSet<String>>()
        sources.forEach { (path, text) ->
            IDENT.findAll(CodeMask.mask(text, hashComments = path.endsWith(".py"))).map { it.value }.toSet().forEach {
                mentionedIn.getOrPut(it) { mutableSetOf() } += path
            }
        }
        return declared.flatMap { (path, names) ->
            names.filter { name -> mentionedIn[name].orEmpty().none { it != path } }.map { UnusedExport(path, it) }
        }.sortedWith(compareBy({ it.path }, { it.name }))
    }

    private fun declarations(path: String, text: String): Set<String>? = when {
        path.endsWith(".kt") -> SourceUnitParsers.kotlin(path, text).declared.filter { name ->
            Regex("""(?m)^(?!\s)(?:@\w+\s+)*(?:public\s+)?(?!private|internal)[^\n]*\b(?:class|object|interface|fun|val|var|typealias)\s+(?:<[^>]*>\s*)?(?:[\w.]+\.)?`?${Regex.escape(name)}\b""")
                .containsMatchIn(text)
        }.toSet()
        path.endsWith(".ts") || path.endsWith(".tsx") -> if (NEXT_CONVENTIONS.containsMatchIn(path)) null else SourceUnitParsers.typescript(path, text).declared
        path.endsWith(".py") && !path.endsWith("__init__.py") && !path.substringAfterLast('/').startsWith("test_") ->
            SourceUnitParsers.python(path, path, text).declared.filter { !it.startsWith("_") && it != it.uppercase() }.toSet()
        else -> null
    }?.filterNot { it in NEVER }?.toSet()
}

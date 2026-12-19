// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.doctor.reachability

import java.nio.file.Files
import java.nio.file.Path

/**
 * Kotlin edges: file A reaches file B when A's executable code names a top-level symbol of B
 * and A can see it (same package, explicit import, star import or fully qualified use).
 */
class KotlinEdges(private val units: List<SourceUnit>) {
    fun edges(): Map<String, Set<String>> {
        val byName = mutableMapOf<String, MutableList<SourceUnit>>()
        units.forEach { u -> u.declared.forEach { byName.getOrPut(it) { mutableListOf() }.add(u) } }
        return units.associate { a ->
            val words = WORD.findAll(a.code).map { it.value }.toSet()
            val targets = words.flatMap { w -> byName[w].orEmpty().filter { b -> b !== a && visible(a, b, w) } }
            a.path to targets.map { it.path }.toSet()
        }
    }

    private fun visible(a: SourceUnit, b: SourceUnit, name: String): Boolean =
        a.module == b.module ||
            a.imports.any { it == "${b.module}.$name" || it == "${b.module}.*" || it.startsWith("${b.module}.$name.") } ||
            a.code.contains("${b.module}.$name")

    private companion object { val WORD = Regex("""\b[A-Za-z_]\w*\b""") }
}

/** TypeScript and Python edges follow import statements to the file they resolve to. */
class ImportEdges(private val repoRoot: Path, private val units: List<SourceUnit>) {
    private val paths = units.map { it.path }.toSet()
    private val pyModules = units.filter { it.language == SourceLanguage.PYTHON }.associateBy { it.module }

    fun edges(): Map<String, Set<String>> = units.filter { it.language != SourceLanguage.KOTLIN }.associate { u ->
        u.path to u.imports.mapNotNull { if (u.language == SourceLanguage.TYPESCRIPT) resolveTs(u.path, it) else resolvePy(u, it) }.toSet()
    }

    private fun resolveTs(from: String, spec: String): String? {
        val base = when {
            spec.startsWith("@/") -> "apps/web/src/" + spec.removePrefix("@/")
            spec.startsWith(".") -> Path.of(from).parent.resolve(spec).normalize().toString().replace('\\', '/')
            else -> return null
        }
        return listOf("", ".ts", ".tsx", "/index.ts", "/index.tsx").map { base + it }.firstOrNull { it in paths && Files.isRegularFile(repoRoot.resolve(it)) }
    }

    private fun resolvePy(from: SourceUnit, spec: String): String? {
        val absolute = if (spec.startsWith(".")) {
            val dots = spec.takeWhile { it == '.' }.length
            val pkg = from.module.split('.').let { parts ->
                val isInit = from.path.endsWith("__init__.py")
                parts.dropLast(if (isInit) dots - 1 else dots)
            }
            (pkg + spec.drop(dots).split('.').filter { it.isNotEmpty() }).joinToString(".")
        } else spec
        var candidate = absolute
        while (candidate.isNotEmpty()) {
            pyModules[candidate]?.let { return it.path }
            candidate = candidate.substringBeforeLast('.', "")
        }
        return null
    }
}

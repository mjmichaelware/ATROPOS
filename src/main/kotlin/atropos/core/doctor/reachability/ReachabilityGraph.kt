// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.doctor.reachability

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText

/** Files reachable from real entry points, and the production files nothing reaches. */
data class ReachabilityResult(val entries: Set<String>, val reachable: Set<String>, val unreachable: List<String>, val scanned: Int)

/**
 * SD12-AF-03. A file-level call graph across Kotlin, TypeScript and Python, walked from the
 * real entry points: the CLI main, mains registered in Gradle builds, Android activities and
 * services in the manifest, Next.js pages, layouts and route handlers, and Python `__main__`
 * modules and scripts. Kotlin edges need a real reference in executable code to a symbol in
 * the same package, an imported symbol, a star-imported package or a fully qualified name;
 * TypeScript and Python edges follow import statements. A name in a comment or a string is
 * not a call.
 */
class ReachabilityGraph(private val repoRoot: Path) {

    fun analyse(): ReachabilityResult {
        val units = KOTLIN_ROOTS.flatMap { kotlinUnits(it) } + TS_ROOTS.flatMap { tsUnits(it) } + PY_ROOTS.flatMap { pyUnits(it) }
        val byPath = units.associateBy { it.path }
        val entries = entryPoints(units)
        val edges = KotlinEdges(units.filter { it.language == SourceLanguage.KOTLIN }).edges() +
            ImportEdges(repoRoot, units).edges()
        val reachable = mutableSetOf<String>()
        val queue = ArrayDeque(entries.filter { it in byPath })
        while (queue.isNotEmpty()) {
            val next = queue.removeFirst()
            if (!reachable.add(next)) continue
            edges[next].orEmpty().filter { it !in reachable }.forEach { queue.add(it) }
        }
        val unreachable = units.map { it.path }.filter { it !in reachable }.sorted()
        return ReachabilityResult(entries, reachable, unreachable, units.size)
    }

    private fun entryPoints(units: List<SourceUnit>): Set<String> = buildSet {
        add("src/main/kotlin/atropos/Main.kt")
        val gradleMains = listOf("build.gradle.kts", "core/build.gradle.kts", "app/build.gradle.kts")
            .map { repoRoot.resolve(it) }.filter { it.isRegularFile() }
            .flatMap { MAIN_CLASS.findAll(it.readText()).map { m -> m.groupValues[1] }.toList() }
        units.filter { it.language == SourceLanguage.KOTLIN }.forEach { u ->
            val fileClass = u.module + "." + u.path.substringAfterLast('/').removeSuffix(".kt") + "Kt"
            if (fileClass in gradleMains || gradleMains.any { g -> u.module == g.substringBeforeLast('.') && g.substringAfterLast('.') in u.declared }) add(u.path)
        }
        val manifest = repoRoot.resolve("app/src/main/AndroidManifest.xml")
        if (manifest.isRegularFile()) {
            val components = ANDROID_COMPONENT.findAll(manifest.readText()).map { it.groupValues[1] }.toList()
            units.filter { it.path.startsWith("app/") }.forEach { u ->
                if (components.any { c -> c.substringAfterLast('.') in u.declared }) add(u.path)
            }
        }
        units.filter { it.language == SourceLanguage.TYPESCRIPT && NEXT_ENTRY.containsMatchIn(it.path) }.forEach { add(it.path) }
        units.filter { it.language == SourceLanguage.PYTHON && (it.path.endsWith("__main__.py") || "/scripts/" in it.path) }.forEach { add(it.path) }
    }

    private fun walk(root: String, ext: Set<String>): List<Pair<String, String>> {
        val dir = repoRoot.resolve(root)
        if (!dir.isDirectory()) return emptyList()
        return Files.walk(dir).use { s ->
            s.filter { it.isRegularFile() && it.extension in ext && !EXCLUDED.containsMatchIn(it.toString().replace('\\', '/')) }
                .map { repoRoot.relativize(it).toString().replace('\\', '/') to it.readText() }.toList()
        }
    }

    private fun kotlinUnits(root: String) = walk(root, setOf("kt")).map { (p, t) -> SourceUnitParsers.kotlin(p, t) }
    private fun tsUnits(root: String) = walk(root, setOf("ts", "tsx")).filterNot { TEST_FILE.containsMatchIn(it.first) }
        .map { (p, t) -> SourceUnitParsers.typescript(p, t) }
    private fun pyUnits(root: String) = walk(root, setOf("py")).filterNot { TEST_FILE.containsMatchIn(it.first) }.map { (p, t) ->
        val module = p.removePrefix("$root/").removeSuffix(".py").removeSuffix("/__init__").replace('/', '.')
        SourceUnitParsers.python(p, module, t)
    }

    companion object {
        val KOTLIN_ROOTS = listOf("src/main/kotlin", "core/src/commonMain/kotlin", "app/src/main/java")
        val TS_ROOTS = listOf("apps/web/src")
        val PY_ROOTS = listOf("apps/specgraph-foundry/src")
        private val MAIN_CLASS = Regex("""mainClass(?:\.set\(|\s*=\s*)\s*"([\w.]+)"""")
        private val ANDROID_COMPONENT = Regex("""<(?:activity|service|receiver|provider|application)\b[^>]*android:name="([\w.]+)"""")
        private val NEXT_ENTRY = Regex("""/app/(?:.+/)?(?:page|layout|route|loading|error|not-found|template|default|middleware)\.tsx?$|/middleware\.ts$|/proxy\.ts$""")
        private val EXCLUDED = Regex("""/(node_modules|build|dist|\.next|generated)/""")
        private val TEST_FILE = Regex("""(\.test\.|\.spec\.|/tests?/|/__tests__/|/test_[^/]*\.py$)""")
    }
}

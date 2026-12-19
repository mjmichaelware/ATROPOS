// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.charter

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import kotlin.io.path.extension
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText

/** One charter as written in source, with the test file and scope (class or function) it governs. */
data class ChartedTest(
    val file: String,
    val scope: String,
    val id: String,
    val guards: List<String>,
    val statement: String,
    val hit: String,
    val miss: String,
    val reviewBy: String
)

/** A test scope (class or `@Test` function) that carries no charter, directly or through its class. */
data class UnchartedTest(val file: String, val scope: String)

data class CharterCensus(val charters: List<ChartedTest>, val uncharted: List<UnchartedTest>) {
    val duplicateIds: Set<String> get() = charters.groupBy { it.id }.filterValues { it.size > 1 }.keys
}

/**
 * SD12-TT-02. Reads every `@Charter` from test sources by parsing source text, so it works on
 * ATROPOS itself and on any Kotlin project ATROPOS builds.
 */
object CharterRegistry {
    val DEFAULT_TEST_ROOTS = listOf("src/test/kotlin", "core/src/commonTest/kotlin", "core/src/jvmTest/kotlin")

    /** The annotation's own name, so renaming [Charter] cannot silently break the parser. */
    val ANNOTATION_NAME: String = Charter::class.simpleName ?: "Charter"

    private val CHARTER = Regex("""@$ANNOTATION_NAME\s*\((.*?)\)\s*(?=(?:@\w+[^\n]*\s*)*(?:(?:internal|private|public|open|abstract)\s+)*(?:class|object|fun)\b)""", RegexOption.DOT_MATCHES_ALL)
    private val DECL = Regex("""(?:class|object)\s+(\w+)|fun\s+(`[^`]+`|\w+)""")
    private val TEST_FUN = Regex("""@Test\b[\s\S]*?fun\s+(`[^`]+`|\w+)""")
    private val STRING_ARG = Regex("""(\w+)\s*=\s*"((?:[^"\\]|\\.)*)"""")
    private val ARRAY_ARG = Regex("""guards\s*=\s*(?:\[|arrayOf\()([^\])]*)[\])]""")

    fun load(repoRoot: Path, testRoots: List<String> = DEFAULT_TEST_ROOTS): CharterCensus {
        val charters = mutableListOf<ChartedTest>()
        val uncharted = mutableListOf<UnchartedTest>()
        for (root in testRoots) {
            val dir = repoRoot.resolve(root)
            if (!Files.isDirectory(dir)) continue
            Files.walk(dir).use { paths ->
                paths.filter { it.isRegularFile() && it.extension == "kt" }.sorted().forEach { file ->
                    val rel = repoRoot.relativize(file).toString().replace('\\', '/')
                    val census = parse(rel, file.readText())
                    charters += census.charters
                    uncharted += census.uncharted
                }
            }
        }
        return CharterCensus(charters, uncharted)
    }

    /** Parses one test file. A class-level charter covers every `@Test` function in that file. */
    fun parse(file: String, source: String): CharterCensus {
        val found = CHARTER.findAll(source).map { match ->
            val args = match.groupValues[1]
            val strings = STRING_ARG.findAll(args).associate { it.groupValues[1] to it.groupValues[2] }
            val guards = ARRAY_ARG.find(args)?.groupValues?.get(1)
                ?.split(',')?.map { it.trim().trim('"') }?.filter { it.isNotEmpty() }.orEmpty()
            val decl = DECL.find(source, match.range.last + 1)
            val scope = decl?.let { (it.groupValues[1].ifEmpty { it.groupValues[2] }).trim('`') } ?: "?"
            ChartedTest(file, scope, strings["id"].orEmpty(), guards, strings["statement"].orEmpty(),
                strings["hit"].orEmpty(), strings["miss"].orEmpty(), strings["reviewBy"].orEmpty())
        }.toList()
        val testFunctions = TEST_FUN.findAll(source).map { it.groupValues[1].trim('`') }.toList()
        if (testFunctions.isEmpty()) return CharterCensus(found, emptyList())
        val classCovered = found.any { c -> testFunctions.none { it == c.scope } }
        val uncharted = if (classCovered) emptyList() else testFunctions
            .filter { name -> found.none { it.scope == name } }
            .map { UnchartedTest(file, it) }
        return CharterCensus(found, uncharted)
    }

    /** Problems that make a charter unusable as a goal: blank fields or a statement that is not if-then. */
    fun defects(charter: ChartedTest): List<String> = buildList {
        if (charter.id.isBlank()) add("charter has no id")
        if (charter.guards.isEmpty()) add("charter guards nothing")
        if (!charter.statement.trimStart().startsWith("If ", ignoreCase = true)) add("statement is not an if-then sentence")
        if (charter.hit.isBlank()) add("charter does not say what hitting the goal means")
        if (charter.miss.isBlank()) add("charter does not say what missing the goal means")
    }

    /** Stable SHA-256 of a charter's content, so a charter cannot be quietly rewritten after the result. */
    fun fingerprint(charter: ChartedTest): String {
        val canonical = listOf(charter.id, charter.guards.sorted().joinToString(","), charter.statement,
            charter.hit, charter.miss).joinToString("\u001f")
        return MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}

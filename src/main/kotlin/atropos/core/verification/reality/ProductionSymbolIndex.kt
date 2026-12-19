// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.reality

import atropos.core.verification.sham.KotlinFunctions
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.isDirectory
import kotlin.io.path.readText

/**
 * SD12-AF-05. Package -> top-level names declared in production Kotlin, and the subset of them a
 * given test file can reach through its package, explicit imports and wildcard imports.
 */
class ProductionSymbolIndex(private val byPackage: Map<String, Set<String>>) {

    fun namesInScope(testSource: String): Set<String> {
        val names = mutableSetOf<String>()
        PACKAGE.find(testSource)?.let { names += byPackage[it.groupValues[1]].orEmpty() }
        IMPORT.findAll(testSource).forEach { m ->
            val (path, star, alias) = m.destructured
            if (star.isNotEmpty()) {
                names += byPackage[path].orEmpty()
            } else {
                val owner = path.substringBeforeLast('.', "")
                val last = path.substringAfterLast('.')
                if (last in byPackage[owner].orEmpty() || (path.startsWith("atropos.") && last.first().isUpperCase())) {
                    names += alias.ifEmpty { last }
                }
            }
        }
        return names
    }

    companion object {
        val PRODUCTION_ROOTS = listOf("src/main/kotlin", "core/src/commonMain/kotlin", "core/src/jvmMain/kotlin", "core/src/androidMain/kotlin")
        private val PACKAGE = Regex("""(?m)^\s*package\s+([\w.]+)""")
        private val IMPORT = Regex("""(?m)^\s*import\s+([\w.]+?)(\.\*)?(?:\s+as\s+(\w+))?\s*$""")
        private val TOP_DECL = Regex(
            """(?m)^(?:(?:@\w+(?:\([^)]*\))?|public|internal|private|protected|data|enum|sealed|abstract|open|inline|value|annotation""" +
                """|operator|infix|suspend|const|tailrec|expect|actual)\s+)*(?:fun\s+interface|fun|class|object|interface|val|var|typealias)""" +
                """\s+(?:<[^>]*>\s*)?(?:[\w.]+\.)?(\w+)"""
        )

        /** Reads every production root under [repoRoot]; roots that do not exist contribute nothing. */
        fun of(repoRoot: Path): ProductionSymbolIndex {
            val map = mutableMapOf<String, MutableSet<String>>()
            PRODUCTION_ROOTS.map { repoRoot.resolve(it) }.filter { it.isDirectory() }.forEach { root ->
                Files.walk(root).use { stream ->
                    stream.filter { it.extension == "kt" }.forEach { file ->
                        val text = file.readText()
                        val pkg = PACKAGE.find(text)?.groupValues?.get(1).orEmpty()
                        map.getOrPut(pkg) { mutableSetOf() } += declaredNames(text)
                    }
                }
            }
            return ProductionSymbolIndex(map)
        }

        fun declaredNames(source: String): Set<String> =
            TOP_DECL.findAll(KotlinFunctions.mask(source).first).map { it.groupValues[1] }.toSet()
    }
}

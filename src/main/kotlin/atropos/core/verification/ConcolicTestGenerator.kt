/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.verification

import atropos.core.verification.reality.ProductionSymbolIndex
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.isDirectory
import kotlin.io.path.nameWithoutExtension

/**
 * ATOM-CON-006: tests that push code to the other side of its branches.
 *
 * Only a file that branches has another side. What the code should do there is the [author]'s to
 * say; with no author connected nothing is written.
 */
class ConcolicTestGenerator(private val author: GeneratedTestAuthor? = null) {
    /** The test files written under [worktree], for its own production code. */
    fun generateCoverageTests(worktree: Path): List<Path> {
        val sources = worktree.resolve("src/main/kotlin")
        if (author == null || !sources.isDirectory()) return emptyList()
        val index = ProductionSymbolIndex.of(worktree)
        val files = Files.walk(sources).use { paths -> paths.filter { it.extension == "kt" }.sorted().toList() }

        return files.mapNotNull { file ->
            val source = Files.readString(file)
            if (!BRANCH.containsMatchIn(source)) return@mapNotNull null
            val packageName = PACKAGE.find(source)?.groupValues?.get(1).orEmpty()
            val target = file.nameWithoutExtension
            val testClass = "${target}BoundaryTest"
            val test = author.write(GeneratedTestRequest(target, testClass, packageName, source, FOCUS))
                ?.takeIf { GeneratedTestScreen.refusals(it, target, index.namesInScope(it)).isEmpty() }
                ?: return@mapNotNull null
            val folder = worktree.resolve("src/test/kotlin").resolve(packageName.replace('.', '/'))
            Files.createDirectories(folder)
            // A test somebody already wrote under this name stays as it is.
            folder.resolve("$testClass.kt").takeIf { Files.notExists(it) }?.also { Files.writeString(it, test) }
        }
    }

    private companion object {
        val BRANCH = Regex("""\b(?:if|when|while)\s*[({]""")
        val PACKAGE = Regex("""(?m)^\s*package\s+([\w.]+)""")
        const val FOCUS = "Input that takes each branch both ways: the values just below, at and just above every " +
            "limit, the largest and smallest numbers, zero, null where it is allowed, and empty text and lists."
    }
}

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.orchestration

import atropos.core.factory.GeneratedTree
import atropos.core.parser.PythonSourceCheck
import java.nio.file.Files
import java.nio.file.Path

/**
 * What is wrong with a test whatever the program does: it cannot work, the project's own check
 * never runs it, or it never touches the program. That needs no referee, because nobody has to be
 * believed. Languages with a compiler hear the first of these from there.
 */
class TestFileCheck(private val python: PythonSourceCheck = PythonSourceCheck()) {
    fun faults(project: Path, path: String, source: String): List<String> {
        if (!PYTHON_TEST.containsMatchIn(path)) return emptyList()
        val check = project.resolve("verify.sh")
        val byUnittest = Files.isRegularFile(check) && "unittest discover" in Files.readString(check)
        return python.faults(source, asTests = byUnittest, program = modules(project)) + unwritten(project, source)
    }

    /** Files the test reads that neither the project has nor the test writes itself. */
    private fun unwritten(project: Path, source: String): List<String> =
        READS.findAll(source).filter { read ->
            val name = read.groupValues[1]
            !Files.exists(project.resolve(name)) && !Files.exists(project.resolve("tests").resolve(name)) && source.split(name).size == 2
        }.map { read ->
            "line ${source.substring(0, read.range.first).count { it == '\n' } + 1}: it reads '${read.groupValues[1]}', and nobody writes that file: put the input into the test"
        }.toList()

    /** The names under which the program can be imported or run: its files and the folders they are in. */
    private fun modules(project: Path): Set<String> =
        GeneratedTree.files(project).filter { it.endsWith(".py") && !RepairBrief.isTest(it) }
            .flatMap { it.removeSuffix(".py").split('/') }.filterNot { it.startsWith("__") }.toSet()

    private companion object {
        /** The files that the test runner opens; others in the same folder are helpers. */
        val PYTHON_TEST = Regex("""(^|/)test[^/]*\.py$""")

        /** open('a/b.txt'), open('a/b.txt', 'r') and the like, with the name written out. Not what opens to write. */
        val READS = Regex("""\bopen\(\s*['"]([^'"{}]+)['"]\s*(?:,\s*['"]r[bt]?['"]\s*)?(?:\)|,\s*(?!mode)\w+\s*=)""")
    }
}

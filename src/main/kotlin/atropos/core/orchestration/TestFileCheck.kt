/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.orchestration

import atropos.core.parser.PythonSourceCheck
import java.nio.file.Files
import java.nio.file.Path

/**
 * What is wrong with a test whatever the program does: it cannot work, or the project's own check
 * never runs it. That needs no referee, because nobody has to be believed. Languages with a
 * compiler hear it from there.
 */
class TestFileCheck(private val python: PythonSourceCheck = PythonSourceCheck()) {
    fun faults(project: Path, path: String, source: String): List<String> {
        if (!PYTHON_TEST.containsMatchIn(path)) return emptyList()
        val check = project.resolve("verify.sh")
        val byUnittest = Files.isRegularFile(check) && "unittest discover" in Files.readString(check)
        return python.faults(source, asTests = byUnittest)
    }

    private companion object {
        /** The files that the test runner opens; others in the same folder are helpers. */
        val PYTHON_TEST = Regex("""(^|/)test[^/]*\.py$""")
    }
}

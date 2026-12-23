/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.parser

import atropos.core.policy.BoundedProcessRunner
import atropos.core.policy.SecretEnvironment
import java.io.File
import java.nio.file.Path

/**
 * What in a Python file cannot work, found without running it: broken syntax, names nobody
 * defines, parts of the standard library that do not exist. Other languages have a compiler for that.
 */
class PythonSourceCheck(private val runner: BoundedProcessRunner = BoundedProcessRunner()) {
    /**
     * One line for each fault, with its place. Empty as well when there is no Python here to ask.
     *
     * @param asTests also names the tests that Python's own test runner would pass over.
     * @param program the modules this file is there to test. Not touching any of them is a fault.
     */
    fun faults(code: String, asTests: Boolean = false, program: Set<String> = emptySet()): List<String> {
        val python = interpreter ?: return emptyList()
        val result = runCatching {
            runner.run(
                // Isolated, so that no file of the project is taken for one of Python's own.
                command = listOfNotNull(python, "-I", "-c", script, "tests".takeIf { asTests }) + program.map { "of:$it" },
                directory = Path.of(System.getProperty("java.io.tmpdir")),
                timeoutMillis = TIMEOUT_MS, maxOutputBytes = MAX_BYTES, maxOutputLines = MAX_LINES,
                environment = mapOf("PYTHONIOENCODING" to "utf-8"),
                removeEnvironmentKeys = SecretEnvironment.keys(),
                standardInput = code.toByteArray(), narrate = false
            )
        }.getOrNull()
        return if (result?.exitCode == 0) result.stdout.lines().filter(String::isNotBlank) else emptyList()
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
        const val MAX_BYTES = 64 * 1024
        const val MAX_LINES = 200

        val script: String by lazy {
            checkNotNull(PythonSourceCheck::class.java.getResource("/atropos/python/source_check.py")) { "source_check.py is missing" }.readText()
        }

        val interpreter: String? by lazy {
            (listOf("/usr/bin") + System.getenv("PATH").orEmpty().split(File.pathSeparator))
                .map { File(it, "python3") }.firstOrNull(File::canExecute)?.absolutePath
        }
    }
}

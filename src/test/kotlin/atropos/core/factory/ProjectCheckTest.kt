/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.factory

import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

@Charter(
    id = "CH-project-check-01",
    guards = ["SD12-AF-02"],
    statement = "If the check of a generated project passes, then at least one of its tests ran and none failed.",
    hit = "A project with a passing test passes; a failing test, no test at all, or a language without a layout does not.",
    miss = "A project without a single test is reported as verified, or the check breaks before it can give its reason.",
    reviewBy = "2027-06-23"
)
class ProjectCheckTest {
    private data class Outcome(val exit: Int, val output: String)

    private fun check(language: ProjectLanguage, files: Map<String, String>): Outcome {
        val project = Files.createTempDirectory("check-")
        (ProjectLanguageLayout.forLanguage(language).foundation("app") + files).forEach { (path, text) ->
            val target = project.resolve(path)
            Files.createDirectories(target.parent)
            Files.writeString(target, text)
        }
        val log: Path = Files.createTempFile("check-", ".log")
        val process = ProcessBuilder("sh", "verify.sh").directory(project.toFile())
            .redirectErrorStream(true).redirectOutput(log.toFile()).start()
        check(process.waitFor(180, TimeUnit.SECONDS)) { "the check of a $language project did not end" }
        return Outcome(process.exitValue(), Files.readString(log))
    }

    /** The same project three times: with a test that holds, with one that does not, and with none. */
    private fun judge(language: ProjectLanguage, program: Pair<String, String>, test: Pair<String, String>) {
        val good = check(language, mapOf(program, test))
        assertEquals(0, good.exit, good.output)
        assertNotEquals(0, check(language, mapOf(program, test.first to test.second.replace("5", "6"))).exit, "$language, failing test")
        assertNotEquals(0, check(language, mapOf(program)).exit, "$language, no test")
    }

    @Test
    fun `a Python project is judged by its tests`() = judge(
        ProjectLanguage.PYTHON,
        "main.py" to "def add(a, b):\n    return a + b\n",
        "tests/test_main.py" to "import unittest\nfrom main import add\n\n\nclass AddTest(unittest.TestCase):\n" +
            "    def test_adds(self):\n        self.assertEqual(add(2, 3), 5)\n"
    )

    @Test
    fun `a Go project is judged by its tests`() = judge(
        ProjectLanguage.GO,
        "main.go" to "package main\n\nfunc add(a, b int) int { return a + b }\n\nfunc main() {}\n",
        "main_test.go" to "package main\n\nimport \"testing\"\n\nfunc TestAdd(t *testing.T) {\n\tif add(2, 3) != 5 {\n\t\tt.Fatal(\"wrong\")\n\t}\n}\n"
    )

    @Test
    fun `a language without a layout is refused with the reason`() {
        val without = ProjectLanguage.entries.first { ProjectEntryFiles.of(it, "app") == null }
        val outcome = check(without, emptyMap())
        assertNotEquals(0, outcome.exit)
        assertContains(outcome.output, "no scaffold for ${without.displayName}")
    }
}

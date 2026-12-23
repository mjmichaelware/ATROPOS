/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.cli.commands

import atropos.core.policy.BoundedProcessRunner
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@Charter(
    id = "CH-workspace-reports-01",
    guards = ["SD12-AF-02"],
    statement = "If a command reports on the project, then its answer comes from the files that are there.",
    hit = "Adding a file changes what the map lists, what lint counts and what search finds.",
    miss = "Lint reports no problems without opening a file.",
    reviewBy = "2027-06-23"
)
class WorkspaceReportsTest {
    private val root: Path = Files.createTempDirectory("atropos-workspace-").toRealPath()

    private fun git(vararg arguments: String) {
        val result = BoundedProcessRunner().run(listOf("git") + arguments, root)
        assertEquals(0, result.exitCode, result.stderr)
    }

    private fun track(path: String, text: String) {
        val file = root.resolve(path)
        Files.createDirectories(file.parent)
        Files.writeString(file, text)
        git("add", path)
    }

    @Test
    fun answers_follow_the_files() {
        git("init", "-q")
        track("src/main/kotlin/demo/core/Rules.kt", "package demo.core\n\nclass Rules\n")
        val reports = WorkspaceReports(root)

        assertEquals(listOf("1 files, 1 names", "demo.core  1 files, 1 names"), reports.map())
        assertTrue(reports.lint().single().endsWith("1 source files checked against the architecture rules: 0 problems"))
        assertTrue(reports.grep("Leaky").single().startsWith("No tracked file"))

        track("src/main/kotlin/demo/core/Leaky.kt", "package demo.core\n\nimport androidx.compose.material3.Text\n\nclass Leaky\n")

        assertEquals("2 files, 2 names", reports.map().first())
        assertEquals("src/main/kotlin/demo/core/Leaky.kt:5  class Leaky", reports.map("Leaky").last())
        val lint = reports.lint()
        assertTrue(lint.first().endsWith("2 source files checked against the architecture rules: 1 problems"), lint.first())
        assertTrue(lint.last().startsWith("src/main/kotlin/demo/core/Leaky.kt"), lint.last())
        assertEquals(listOf("src/main/kotlin/demo/core/Leaky.kt:5:class Leaky"), reports.grep("class Leaky"))
    }

    @Test
    fun a_folder_without_git_is_reported_as_a_failure() {
        assertTrue(WorkspaceReports(root).lint().single().startsWith("lint could not list"))
    }
}

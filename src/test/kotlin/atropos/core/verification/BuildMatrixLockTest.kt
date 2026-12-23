// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification

import atropos.core.dag.DagNode
import atropos.core.dag.DagNodeAction
import atropos.core.verification.charter.Charter
import atropos.core.policy.BoundedProcessRunner
import atropos.core.security.RedactionFilter
import atropos.core.security.SourceSecretScanner
import atropos.core.worktree.BoundedGitWorktreeCommandRunner
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-build-matrix-01",
    guards = ["SD12-AF-02"],
    statement = "If ATROPOS checks a build against its pinned versions, then its own repository must pass and a different Kotlin version must fail.",
    hit = "The real build.gradle.kts of this repository passes the lock and a drifted version is refused by name.",
    miss = "The lock demands a version ATROPOS no longer uses, so no work on ATROPOS itself can ever be completed.",
    reviewBy = "2027-06-23"
)
class BuildMatrixLockTest {
    private val node = DagNode(id = "n1", label = "matrix", action = DagNodeAction.RUN_BUILD)

    private fun lock(root: Path): GateResult = CompletionGateChecks(
        repoRoot = root,
        clock = { Instant.EPOCH },
        processRunner = BoundedProcessRunner(),
        gitRunner = BoundedGitWorktreeCommandRunner(),
        redactionFilter = RedactionFilter(),
        sourceSecretScanner = SourceSecretScanner()
    ).checkBuildMatrix(node)

    @Test
    fun `the lock passes on the build ATROPOS really uses`() {
        val result = lock(Path.of("").toAbsolutePath())
        assertTrue(result.passed, result.detail)
    }

    private fun project(gradle: String, kotlin: String): Path {
        val root = Files.createTempDirectory("matrix-lock-")
        Files.createDirectories(root.resolve("gradle/wrapper"))
        Files.writeString(root.resolve("gradle/wrapper/gradle-wrapper.properties"), "distributionUrl=gradle-$gradle-bin.zip\n")
        Files.writeString(root.resolve("build.gradle.kts"), "plugins { id(\"org.jetbrains.kotlin.jvm\") version \"$kotlin\" }\n")
        return root
    }

    @Test
    fun `a drifted version is refused by name`() {
        assertTrue(lock(project("8.4", "2.0.20")).passed)
        val kotlin = lock(project("8.4", "1.9.24"))
        assertFalse(kotlin.passed)
        assertTrue("1.9.24" in kotlin.detail, kotlin.detail)
        val gradle = lock(project("9.6.0", "2.0.20"))
        assertFalse(gradle.passed)
        assertTrue("9.6.0" in gradle.detail, gradle.detail)
    }
}

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.release

import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

@Charter(
    id = "CH-master-release-01",
    guards = ["SD12-AF-02"],
    statement = "If a master release is sealed, then every platform's artifact was really built and the sealed commit is the one checked out.",
    hit = "Three built artifacts and the right commit are sealed, and the seal changes when an artifact changes.",
    miss = "A release is sealed with an artifact that was never built, or under a commit that is not checked out.",
    reviewBy = "2027-06-23"
)
class FinalConvergenceReleaseGateTest {
    private val root = Files.createTempDirectory("atropos-release-").also { root ->
        Files.writeString(root.resolve(".gitignore"), "build/\napps/web/.next/\n")
        git(root, "init", "-q")
        git(root, "add", ".")
        git(root, "-c", "user.name=ATROPOS Test", "-c", "user.email=atropos@example.invalid", "commit", "-q", "-m", "initial")
    }
    private val commit = git(root, "rev-parse", "HEAD")
    private val gate = FinalConvergenceReleaseGate(root)

    @Test
    fun three_built_artifacts_are_sealed_and_the_seal_follows_their_bytes() {
        build("build/libs/ATROPOS.jar", "jar")
        build("apps/web/.next/server/page.js", "page")
        build("apps/web/.next/BUILD_ID", "id")
        build("build/apk/ATROPOS.apk", "apk")

        val first = gate.sealMasterRelease("v1.0.0", commit)
        build("apps/web/.next/server/page.js", "another page")
        val second = gate.sealMasterRelease("v1.0.0", commit)

        assertEquals(setOf("CLI_JAR", "WEB_VERCEL", "ANDROID_APK"), first.artifacts.map { it.platform }.toSet())
        assertEquals(commit, first.gitCommitSha)
        assertEquals(6L, first.artifacts.single { it.platform == "WEB_VERCEL" }.sizeBytes)
        assertNotEquals(first.rootMerkleHash, second.rootMerkleHash)
    }

    @Test
    fun a_platform_that_was_not_built_stops_the_release_and_is_named() {
        build("build/libs/ATROPOS.jar", "jar")
        build("build/apk/ATROPOS.apk", "")

        val refusal = assertFailsWith<IllegalStateException> { gate.sealMasterRelease("v1.0.0", commit) }

        assertTrue(refusal.message.orEmpty().contains("WEB_VERCEL (apps/web/.next)"), refusal.message)
        assertTrue(refusal.message.orEmpty().contains("ANDROID_APK"), refusal.message)
        assertEquals(listOf("CLI_JAR"), gate.auditAllPlatformArtifacts().map { it.platform })
    }

    @Test
    fun a_commit_that_is_not_checked_out_is_refused() {
        build("build/libs/ATROPOS.jar", "jar")
        build("apps/web/.next/BUILD_ID", "id")
        build("build/apk/ATROPOS.apk", "apk")

        val refusal = assertFailsWith<IllegalStateException> { gate.sealMasterRelease("v1.0.0", "abcdef123456") }

        assertTrue(refusal.message.orEmpty().contains("$commit is checked out"), refusal.message)
    }

    private fun build(path: String, content: String) {
        val file = root.resolve(path)
        Files.createDirectories(file.parent)
        Files.writeString(file, content)
    }

    private fun git(directory: Path, vararg arguments: String): String {
        val process = ProcessBuilder(listOf("git") + arguments).directory(directory.toFile()).redirectErrorStream(true).start()
        val text = process.inputStream.bufferedReader().readText().trim()
        check(process.waitFor() == 0) { "git ${arguments.first()} failed: $text" }
        return text
    }
}

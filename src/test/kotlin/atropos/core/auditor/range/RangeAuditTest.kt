// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.auditor.range

import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@Charter(
    id = "CH-range-audit-01",
    guards = ["SD12-AF-08"],
    statement = "If a commit range is audited, then the engine must judge it by the same rules as the CI gate and report the same errors for every rule both run.",
    hit = "Over a temporary repository's range, the engine reports the hard-cap ratchet, placeholders, comment-only atoms, JUnit 5 imports and unbalanced ledger claims exactly where the gate does, and stays silent on legacy files that did not grow.",
    miss = "The engine passes a range the gate refuses, refuses one it passes, or reports an error on a legacy file that only shrank.",
    reviewBy = "2027-06-20"
)
class RangeAuditTest {
    private fun git(dir: Path, vararg args: String): String {
        val p = ProcessBuilder(listOf("git", "-c", "user.name=t", "-c", "user.email=t@t") + args).directory(dir.toFile()).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        check(p.waitFor() == 0) { "git ${args.joinToString(" ")}: $out" }
        return out.trim()
    }

    private fun commit(repo: Path, files: Map<String, String>, message: String = "c"): String {
        files.forEach { (path, text) -> repo.resolve(path).also { Files.createDirectories(it.parent) }.let { Files.writeString(it, text) } }
        git(repo, "add", "-A")
        git(repo, "commit", "-q", "--allow-empty", "-m", message)
        return git(repo, "rev-parse", "HEAD")
    }

    private fun lines(n: Int) = (1..n).joinToString("") { "val v$it = $it\n" }

    private fun repo(): Pair<Path, String> {
        val repo = Files.createTempDirectory("range-audit-")
        git(repo, "init", "-q")
        return repo to commit(repo, mapOf("src/main/Legacy.kt" to lines(600), "src/main/Ok.kt" to "fun ok() = 1\n"))
    }

    @Test
    fun `the engine refuses what the gate refuses`() {
        val (repo, base) = repo()
        val head = commit(repo, mapOf(
            "src/main/Big.kt" to lines(501),
            "src/main/Legacy.kt" to lines(601),
            "src/main/Stub.kt" to "fun stub(): Int = TODO()\n",
            "src/main/Planted.kt" to "// implements SD7-T1-070\n",
            "src/test/kotlin/FooTest.kt" to "import org.junit.jupiter.api.Test\n",
            "docs/PROGRESS_LEDGER.md" to "- SD12-AF-08 VERIFIED\n"
        ), "unrelated")
        val keys = RangeAudit().run(repo, base, head).errors.map { it.key }.toSet()
        assertEquals(setOf(
            "loc-hard-cap|src/main/Big.kt", "loc-hard-cap|src/main/Legacy.kt", "placeholder-code|src/main/Stub.kt",
            "comment-only-atom|src/main/Planted.kt", "foreign-test-framework|src/test/kotlin/FooTest.kt",
            "ledger-claim-unbalanced|docs/PROGRESS_LEDGER.md"
        ), keys)
    }

    @Test
    fun `a legacy file that shrinks, a test placeholder and a balanced claim pass`() {
        val (repo, base) = repo()
        val head = commit(repo, mapOf(
            "src/main/Legacy.kt" to lines(550),
            "src/test/kotlin/PendingTest.kt" to "fun pending(): Int = TODO()\n",
            "src/main/Work.kt" to "fun work() = 2\n",
            "docs/PROGRESS_LEDGER.md" to "- SD12-AF-08 VERIFIED\n"
        ), "SD12-AF-08: real work")
        val report = RangeAudit().run(repo, base, head)
        assertEquals(emptyList(), report.errors, report.errors.toString())
        assertTrue(report.findings.any { !it.error && it.key == "loc-hard-cap|src/main/Legacy.kt" })
    }

    @Test
    fun `keys are in the comparison format and the cli exits by errors`() {
        val (repo, base) = repo()
        val head = commit(repo, mapOf("src/main/Stub.kt" to "fun stub(): Int = TODO()\n"))
        val text = RangeAudit().run(repo, base, head).keysText()
        assertTrue(text.lines().contains("module placeholders"))
        assertTrue(text.lines().contains("error placeholder-code|src/main/Stub.kt"))
        assertEquals(1, RangeAudit.cli(listOf("--range", "$base..$head", "--keys"), repo))
        assertEquals(0, RangeAudit.cli(listOf("--range", "$base..$base"), repo))
        assertEquals(2, RangeAudit.cli(listOf("--range", "nonsense"), repo))
    }
}

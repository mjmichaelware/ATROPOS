// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.balance

import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-claim-balance-01",
    guards = ["SD12-AF-07"],
    statement = "If anything claims an atom is done, then the claim must balance: an existing commit, code changes inside the declared territory and none outside it, every named symbol on an added line of real code, and every named check red at an ancestor and green at the commit.",
    hit = "A claim whose commit, territory diff, named symbols and red-then-green checks all exist is accepted.",
    miss = "A claim with a missing commit, out-of-territory code, a symbol only in a comment, or a green-only check is accepted.",
    reviewBy = "2027-06-20"
)
class ClaimBalancerTest {
    private fun git(dir: Path, vararg args: String): String {
        val p = ProcessBuilder(listOf("git", "-c", "user.name=t", "-c", "user.email=t@t") + args).directory(dir.toFile()).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        check(p.waitFor() == 0) { "git ${args.joinToString(" ")}: $out" }
        return out.trim()
    }

    private fun commit(repo: Path, files: Map<String, String>, message: String): String {
        files.forEach { (path, text) -> repo.resolve(path).also { Files.createDirectories(it.parent) }.let { Files.writeString(it, text) } }
        git(repo, "add", "-A")
        git(repo, "commit", "-q", "-m", message)
        return git(repo, "rev-parse", "HEAD")
    }

    private class Fixture(val repo: Path, val before: String, val work: String, val ledger: CheckLedger)

    private fun fixture(workFiles: Map<String, String>): Fixture {
        val repo = Files.createTempDirectory("claim-balance-")
        git(repo, "init", "-q")
        val before = commit(repo, mapOf("src/core/Seed.kt" to "package core\n\nfun seed() = 0\n"), "seed")
        val work = commit(repo, workFiles, "work")
        return Fixture(repo, before, work, CheckLedger(repo.resolve(".atropos/verification/check-history.tsv")))
    }

    private fun redThenGreen(f: Fixture, id: String = "CH-x") {
        f.ledger.record(CheckRun(id, f.before, false, Instant.parse("2026-12-20T00:00:00Z")))
        f.ledger.record(CheckRun(id, f.work, true, Instant.parse("2026-12-20T01:00:00Z")))
    }

    private fun claim(f: Fixture, symbols: List<String> = listOf("balance"), checks: List<String> = listOf("CH-x")) =
        CompletionClaim("SD12-AF-07", f.work, listOf("src/core/"), symbols, checks, "worker-1")

    @Test
    fun `a claim with every counterpart balances`() {
        val f = fixture(mapOf("src/core/Balance.kt" to "package core\n\nfun balance() = 1\n"))
        redThenGreen(f)
        val result = ClaimBalancer(f.repo, f.ledger).balance(claim(f))
        assertTrue(result.balanced, result.missing.toString())
    }

    @Test
    fun `a symbol that appears only in a comment or a string does not count`() {
        val f = fixture(mapOf("src/core/Balance.kt" to "package core\n\n// balance lives here\nval note = \"balance\"\n"))
        redThenGreen(f)
        val missing = ClaimBalancer(f.repo, f.ledger).balance(claim(f)).missing
        assertEquals(1, missing.size, missing.toString())
        assertTrue("named symbol 'balance'" in missing.single())
    }

    @Test
    fun `code written outside the territory unbalances the claim`() {
        val f = fixture(mapOf("src/core/Balance.kt" to "package core\n\nfun balance() = 1\n", "src/other/Leak.kt" to "fun leak() = 2\n"))
        redThenGreen(f)
        val missing = ClaimBalancer(f.repo, f.ledger).balance(claim(f)).missing
        assertEquals(listOf("code written outside territory: src/other/Leak.kt"), missing)
    }

    @Test
    fun `a check that was never red proves nothing and a red check fails the claim`() {
        val f = fixture(mapOf("src/core/Balance.kt" to "package core\n\nfun balance() = 1\n"))
        f.ledger.record(CheckRun("CH-green", f.work, true, Instant.parse("2026-12-20T01:00:00Z")))
        f.ledger.record(CheckRun("CH-red", f.before, false, Instant.parse("2026-12-20T00:00:00Z")))
        f.ledger.record(CheckRun("CH-red", f.work, false, Instant.parse("2026-12-20T01:00:00Z")))
        val missing = ClaimBalancer(f.repo, f.ledger).balance(claim(f, checks = listOf("CH-green", "CH-red", "CH-none"))).missing
        assertEquals(3, missing.size, missing.toString())
        assertTrue(missing[0].contains("never recorded red"))
        assertTrue(missing[1].contains("is red at"))
        assertTrue(missing[2].contains("no recorded run"))
    }

    @Test
    fun `a commit that does not exist cannot be claimed`() {
        val f = fixture(mapOf("src/core/Balance.kt" to "package core\n\nfun balance() = 1\n"))
        val result = ClaimBalancer(f.repo, f.ledger).balance(claim(f).copy(commit = "deadbeefdeadbeef"))
        assertFalse(result.balanced)
        assertTrue(result.missing.last().contains("does not exist"))
    }

    @Test
    fun `check history survives a restart and a write cut short by a crash`() {
        val f = fixture(mapOf("src/core/Balance.kt" to "package core\n\nfun balance() = 1\n"))
        redThenGreen(f)
        val file = f.repo.resolve(".atropos/verification/check-history.tsv")
        Files.write(file, "CH-x\t${f.work}\tPA".toByteArray(), StandardOpenOption.APPEND)
        val reopened = CheckLedger(file)
        assertEquals(2, reopened.outcomes("CH-x").size)
        assertTrue(ClaimBalancer(f.repo, reopened).balance(claim(f)).balanced)
    }

    @Test
    fun `territory entries match prefixes and globs, not neighbours`() {
        assertTrue(TerritoryPattern.matches("src/core/", "src/core/a/B.kt"))
        assertFalse(TerritoryPattern.matches("src/core", "src/corex/B.kt"))
        assertTrue(TerritoryPattern.matches("src/**/*.kt", "src/a/b/C.kt"))
        assertFalse(TerritoryPattern.matches("src/*.kt", "src/a/C.kt"))
    }
}

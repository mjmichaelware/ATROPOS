package atropos.core.custodian.cleanup

import atropos.core.custodian.CustodianService
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@Charter(
    id = "CH-custodian-cleanup-01",
    guards = ["SD12-AF-06"],
    statement = "If an import is unused in Kotlin, TypeScript or Python, then it must be reported, and the custodian must remove it in its next quiet window as one commit under its own identity, once per window, leaving files with uncommitted work untouched.",
    hit = "Unused imports in all three languages are found and rewritten away while used, aliased, operator, KDoc-linked, template-used and re-exported names stay; the custodian commits once in its window, a restarted custodian does not repeat that window, and a dirty file is skipped.",
    miss = "An unused import survives the clean-up, a used import is removed, the custodian commits outside its window or twice in one window, or it commits a file someone was still editing.",
    reviewBy = "2027-06-20"
)
class CustodianCleanupTest {
    private fun unusedNames(path: String, text: String, reexports: Set<Pair<String, String>> = emptySet()) =
        UnusedImportScanner.scan(path, text, reexports).flatMap { s -> s.unused.map { it.local } }

    @Test
    fun `kotlin unused imports are found and implicit uses are not`() {
        val kt = "package a\n\nimport x.Used\nimport x.Unused\nimport x.getValue\nimport x.Linked\n\n" +
            "/** see [Linked] */\nval v by lazy { Used() }\nval s = \"\"\"\nimport y.InString\n\"\"\"\n"
        assertEquals(listOf("Unused"), unusedNames("A.kt", kt))
        val cleaned = UnusedImportRemover.remove(kt, UnusedImportScanner.scan("A.kt", kt))
        assertNotNull(cleaned)
        assertFalse("import x.Unused" in cleaned)
        assertTrue("import x.Used" in cleaned && "import y.InString" in cleaned)
    }

    @Test
    fun `typescript keeps used and template names and rewrites the brace list`() {
        val ts = "import { A, B as C, D } from './m';\nimport E from 'e';\nexport const f = (x: D) => `\${A}` + E;\n"
        assertEquals(listOf("C"), unusedNames("a.ts", ts))
        assertEquals("import { A, D } from './m';",
            UnusedImportRemover.remove(ts, UnusedImportScanner.scan("a.ts", ts))!!.lines().first())
    }

    @Test
    fun `python handles dotted imports, __all__ and names handed on`() {
        val py = "import os.path\nimport re\nfrom m import (a,\n    b as c)\n__all__ = ['c']\nprint(os.path.sep, a)\n"
        assertEquals(listOf("re"), unusedNames("a.py", py))
        val cleaned = UnusedImportRemover.remove(py, UnusedImportScanner.scan("a.py", py))!!
        assertTrue(cleaned.startsWith("import os.path\nfrom m import"), cleaned)
        assertEquals(emptyList(), unusedNames("pkg/gateway.py", "from .errors import nf\n", setOf("gateway" to "nf")))
        assertEquals(listOf("nf"), unusedNames("pkg/gateway.py", "from .errors import nf\n"))
    }

    @Test
    fun `quiet window wraps midnight and names each occurrence once`() {
        val window = QuietWindow(23, 2, ZoneOffset.UTC)
        assertTrue(window.contains(Instant.parse("2026-12-20T23:30:00Z")))
        assertTrue(window.contains(Instant.parse("2026-12-21T01:30:00Z")))
        assertFalse(window.contains(Instant.parse("2026-12-21T02:00:00Z")))
        assertEquals(window.occurrenceId(Instant.parse("2026-12-20T23:30:00Z")), window.occurrenceId(Instant.parse("2026-12-21T01:30:00Z")))
    }

    private fun git(dir: Path, vararg args: String): String {
        val p = ProcessBuilder(listOf("git", "-c", "user.name=t", "-c", "user.email=t@t") + args).directory(dir.toFile()).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        check(p.waitFor() == 0) { "git ${args.joinToString(" ")}: $out" }
        return out
    }

    @Test
    fun `custodian commits once per window, survives restart and skips dirty files`() {
        val repo = Files.createTempDirectory("custodian-cleanup-")
        git(repo, "init", "-q")
        Files.writeString(repo.resolve("A.kt"), "package a\n\nimport x.Gone\n\nval v = 1\n")
        Files.writeString(repo.resolve("B.kt"), "package a\n\nimport x.Busy\n\nval w = 2\n")
        git(repo, "add", "A.kt", "B.kt")
        git(repo, "commit", "-q", "-m", "seed")
        Files.writeString(repo.resolve("B.kt"), "package a\n\nimport x.Busy\n\nval w = 3\n")

        val window = QuietWindow(2, 5, ZoneOffset.UTC)
        val inside = Instant.parse("2026-12-20T03:00:00Z")
        assertFalse(CustodianService(repo).scheduleCleanup(window, Instant.parse("2026-12-20T12:00:00Z")).ran)

        val first = CustodianService(repo).scheduleCleanup(window, inside)
        assertEquals(listOf("A.kt"), first.cleanedFiles)
        assertEquals(listOf("B.kt"), first.skippedDirtyFiles)
        assertNotNull(first.commit)
        assertFalse("import x.Gone" in Files.readString(repo.resolve("A.kt")))
        assertTrue("import x.Busy" in Files.readString(repo.resolve("B.kt")))
        assertEquals("${CustodianCleanup.IDENTITY_NAME}\n", git(repo, "log", "-1", "--format=%an"))
        assertTrue("B.kt" !in git(repo, "show", "--name-only", "--format=", "HEAD"))

        // A new process: the window log on disk, not memory, says this occurrence is done.
        val again = CustodianService(repo).scheduleCleanup(window, inside.plusSeconds(600))
        assertFalse(again.ran)
        assertEquals(2, git(repo, "rev-list", "--count", "HEAD").trim().toInt())
    }
}

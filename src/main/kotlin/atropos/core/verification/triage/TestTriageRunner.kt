// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.triage

import atropos.core.verification.charter.CharterRegistry
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit

/**
 * SD12-TT-03. Runs [TestTriage] over every test file in a repository. Law-guarding tests are
 * triaged first (INV-*, harvester consent, secret policy), then the rest in path order.
 */
class TestTriageRunner(private val repoRoot: Path) {
    private val lawGuard = Regex("""^(INV-\d{3}|SD12-HV-07|SD4-SEC.*|ST-\d{3})$""")
    private val lawPath = Regex("""(?i)(invariant|secret|redaction|consent|territory|authority)""")

    fun run(): List<TriageDecision> {
        val decisions = mutableListOf<TriageDecision>()
        for (root in CharterRegistry.DEFAULT_TEST_ROOTS) {
            val dir = repoRoot.resolve(root)
            if (!Files.isDirectory(dir)) continue
            Files.walk(dir).use { paths ->
                paths.filter { Files.isRegularFile(it) && it.toString().endsWith(".kt") }.forEach { file ->
                    decisions += triage(file)
                }
            }
        }
        return decisions.sortedWith(compareByDescending<TriageDecision> { it.guardsLaw }.thenBy { it.file })
    }

    private fun triage(file: Path): TriageDecision {
        val rel = repoRoot.relativize(file).toString().replace('\\', '/')
        val source = Files.readString(file)
        val census = CharterRegistry.parse(rel, source)
        val charter = census.charters.firstOrNull()
        val guardsLaw = charter?.guards?.any { lawGuard.matches(it) } == true || lawPath.containsMatchIn(rel)
        val cost = TestCost(
            lines = source.lines().size,
            flakinessSignals = TestTriage.flakinessSignals(source),
            editsNeeded = census.uncharted.size + (charter?.let { CharterRegistry.defects(it).size } ?: 0)
        )
        return TestTriage.decide(TriageInput(rel, charter, cost, defectsCaught(rel), guardsLaw))
    }

    /** Commits touching this test whose message says they fixed something: the test's catch history. */
    private fun defectsCaught(rel: String): Int = runCatching {
        val process = ProcessBuilder("git", "log", "--format=%s", "--", rel)
            .directory(repoRoot.toFile()).redirectErrorStream(true).start()
        val out = process.inputStream.bufferedReader().readText()
        if (!process.waitFor(20, TimeUnit.SECONDS)) process.destroyForcibly()
        out.lines().count { Regex("""(?i)\b(fix|bug|regression|defect)""").containsMatchIn(it) }
    }.getOrDefault(0)
}

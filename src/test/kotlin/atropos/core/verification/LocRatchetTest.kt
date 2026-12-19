package atropos.core.verification

import atropos.core.governance.AgentReputation
import atropos.core.governance.ReputationEvent
import atropos.core.governance.records.GovernanceRecordSink
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

@Charter(
    id = "CH-loc-ratchet-01",
    guards = ["SD12-AF-01"],
    statement = "If a file is judged by the file-size law, then over 350 lines must warn, a new file over 500 or a file crossing 500 or a file over 500 that grew must fail, and a legacy file over 500 that did not grow must only warn, exactly as the CI gate rules; and each confirmed fakery finding must lower its author's reputation by one fixed step.",
    hit = "All five ratchet cases give the CI verdict, line counts match newline counts, a git-tracked legacy file does not block the compile gate, and one failure costs the author exactly one point.",
    miss = "A legacy file blocks unrelated work, a grown file passes, the engine and CI disagree on a count, or a fakery finding leaves reputation unchanged or costs a variable amount.",
    reviewBy = "2027-06-19"
)
class LocRatchetTest {
    private val gate = LocDecompositionGate()

    @Test
    fun `ratchet verdicts match the CI rules`() {
        assertEquals(LocVerdict.WITHIN, gate.judge("a.kt", 350, null).verdict)
        assertEquals(LocVerdict.SOFT_WARNING, gate.judge("a.kt", 351, null).verdict)
        assertEquals(LocVerdict.HARD_FAILURE, gate.judge("a.kt", 501, null).verdict)
        assertEquals(LocVerdict.HARD_FAILURE, gate.judge("a.kt", 501, 500).verdict)
        assertEquals(LocVerdict.HARD_FAILURE, gate.judge("a.kt", 620, 600).verdict)
        assertEquals(LocVerdict.LEGACY_WARNING, gate.judge("a.kt", 600, 600).verdict)
        assertEquals(LocVerdict.LEGACY_WARNING, gate.judge("a.kt", 590, 600).verdict)
    }

    private fun git(dir: Path, vararg args: String) {
        val p = ProcessBuilder(listOf("git") + args).directory(dir.toFile()).redirectErrorStream(true).start()
        p.inputStream.readBytes()
        check(p.waitFor() == 0) { "git ${args.toList()} failed" }
    }

    @Test
    fun `a tracked legacy file only warns and a grown one fails`() {
        val root = Files.createTempDirectory("loc")
        git(root, "init", "-q")
        git(root, "config", "user.email", "t@t")
        git(root, "config", "user.name", "t")
        val file = root.resolve("src/main/kotlin/Big.kt")
        Files.createDirectories(file.parent)
        Files.writeString(file, "val x = 1\n".repeat(600))
        git(root, "add", "-A")
        git(root, "commit", "-q", "-m", "legacy")
        assertEquals(LocVerdict.LEGACY_WARNING, gate.checkDirectoryRatchet(root).single().verdict)
        Files.writeString(file, "val x = 1\n".repeat(601))
        val grown = gate.checkDirectoryRatchet(root).single()
        assertEquals(LocVerdict.HARD_FAILURE, grown.verdict)
        assertEquals(601, grown.lines)
        assertEquals(600, grown.before)
    }

    @Test
    fun `each confirmed fakery costs exactly one point and is shipped`() {
        val kinds = mutableListOf<String>()
        val reputation = AgentReputation(object : GovernanceRecordSink {
            override fun emit(kind: String, fields: Map<String, Any?>) { kinds += kind }
            override fun flush() = true
        })
        reputation.record("gemini", ReputationEvent.CONFIRMED_FAKERY)
        reputation.record("gemini", ReputationEvent.CONFIRMED_FAKERY)
        assertEquals(-2, reputation.score("gemini"))
        assertEquals(listOf("REPUTATION", "REPUTATION"), kinds)
    }
}

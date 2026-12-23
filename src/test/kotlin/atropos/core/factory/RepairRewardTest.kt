/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.factory

import atropos.core.autonomy.RewardPenaltyStore
import atropos.core.dag.DagNode
import atropos.core.dag.DagNodeAction
import atropos.core.dag.DagStore
import atropos.core.dopamine.ProviderDopamineRewardTracker
import atropos.core.orchestration.WaveAnswer
import atropos.core.orchestration.waveRequest
import atropos.core.provider.ProviderFailureMemoryStore
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

@Charter(
    id = "CH-repair-reward-01",
    guards = ["SD12-HV-01"],
    statement = "If a provider is rewarded for a repair, then the step it repaired has passed its check since.",
    hit = "The reward arrives when the repaired step is done, and only once.",
    miss = "A repair is rewarded the moment it is written, also when the same check fails again right after.",
    reviewBy = "2027-06-23"
)
class RepairRewardTest {
    private val root: Path = Files.createTempDirectory("repair-reward-")
    private val store = DagStore(root)

    private fun step(id: String) = DagNode(
        id = id, label = "sh verify.sh", action = DagNodeAction.RUN_TEST,
        createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH, metaFile = root.resolve("placeholder")
    )

    /** The rewards paid after each run of the check, and at the end. */
    private fun paid(vararg passes: Boolean): List<Int> {
        val dag = store.createDag("check", listOf(step("check")), "run")
        val freeze = FactoryAcceptanceFreeze.create("a".repeat(64), "b".repeat(64), listOf("check"), "CLI@1-1")
        var rewards = 0
        var run = 0
        val seen = mutableListOf<Int>()
        FactoryObligationLoop(store, repoRoot = root).executeUntilSettled(
            dag.id, freeze,
            { _, failed, log, attempt -> RepairAtomResult(true, RepairAtom.spawn(failed, log, attempt), "written", whenPassed = { rewards++ }) }
        ) { ready ->
            seen += rewards
            if (passes[run++]) ready.map { it.id }.toSet() else emptySet()
        }
        return seen + rewards
    }

    @Test
    fun `a repair is rewarded once its step has passed`() {
        assertEquals(listOf(0, 0, 1), paid(false, true))
        assertEquals(listOf(0, 0, 0, 1), paid(false, false, true))
        assertEquals(listOf(0, 0), paid(true))
        assertEquals(0, paid(false, false, false, false).last())
    }

    @Test
    fun `the provider that wrote the repair is the one that is paid`() {
        val project = root.resolve("project")
        ProjectLanguageLayout.forLanguage(ProjectLanguage.PYTHON).foundation("tool").forEach { (path, text) ->
            Files.createDirectories(project.resolve(path).parent)
            Files.writeString(project.resolve(path), text)
        }
        Files.writeString(project.resolve("main.py"), "def add(a, b):\n    return a + b\n")
        Files.createDirectories(project.resolve("tests"))
        Files.writeString(project.resolve("tests/test_main.py"), "from main import add\n\n\ndef test_adds():\n    assert add(2, 3) == 5\n")
        val works = "import unittest\n\nfrom main import add\n\n\nclass Adds(unittest.TestCase):\n    def test_adds(self):\n        self.assertEqual(add(2, 3), 5)\n"
        val folder = root.resolve("rewards").toFile()
        val tracker = ProviderDopamineRewardTracker(RewardPenaltyStore(folder, folder.resolve("rewards.tsv")), ProviderFailureMemoryStore())
        val result = FactoryRepairRouter(root, store, dopamineTracker = tracker, model = { _, _ -> WaveAnswer.Text("the-author", works) })
            .repair("d", step("check"), "Ran 0 tests in 0.000s", 1, project, waveRequest("a Python tool that adds two numbers", project))
        assertEquals(listOf("tests/test_main.py"), result.patchedFiles)
        assertEquals(0.0, tracker.getNetRewardScore("the-author"))
        result.whenPassed()
        assertEquals(1.0, tracker.getNetRewardScore("the-author"))
    }
}

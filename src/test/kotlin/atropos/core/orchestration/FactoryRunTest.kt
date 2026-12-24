/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.orchestration

import atropos.core.AIProvider
import atropos.core.ProviderFactory
import atropos.core.dag.DagStore
import atropos.core.factory.AppFactoryRouter
import atropos.core.factory.AppProjectMutationGate
import atropos.core.factory.AppVerificationHelper
import atropos.core.factory.FactoryAcceptanceFreeze
import atropos.core.factory.FactoryClarificationRequest
import atropos.core.factory.FactoryClarificationRequired
import atropos.core.factory.FactoryDelivery
import atropos.core.factory.GeneratedTree
import atropos.core.provider.ProviderCascadeRouter
import atropos.core.provider.ProviderCircuitBreaker
import atropos.core.specgraph.DocumentReader
import atropos.core.specgraph.FoundrySteps
import atropos.core.verification.charter.Charter
import atropos.core.worktree.BoundedGitWorktreeCommandRunner
import atropos.core.worktree.GitWorktreeOperation
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@Charter(
    id = "CH-factory-run-01",
    guards = ["SD12-AF-02"],
    statement = "If a factory run reports success, then the project it names passed its own check and is committed as it stands.",
    hit = "A wrong program is repaired in the folder that is checked, and the delivered files, hashes and commit are the real ones.",
    miss = "A run succeeds with a failing project, with a check that was weakened, or with a commit or hash that was made up.",
    reviewBy = "2027-06-23"
)
class FactoryRunTest {
    /** A provider that failed in another test of this program is passed over in this one as well. */
    @BeforeTest
    fun everybodyIsWell() = ProviderCircuitBreaker.reset()

    private val root: Path = Files.createTempDirectory("factory-run-")
    private val project: Path = root.resolve(".atropos/generated-projects/tool-r1")
    private val request = waveRequest("a command line tool in Python that adds two numbers", project)
    private val repairs = mutableListOf<String>()
    private val nobodyReads = DocumentReader(root, FoundrySteps({ _, _, _ -> WaveAnswer.Unavailable("no reader in this test") }))

    private val wrong = "def add(a, b):\n    return a - b\n"
    private val right = "def add(a, b):\n    return a + b\n"
    private val test = "import unittest\nfrom main import add\n\n\nclass AddTest(unittest.TestCase):\n" +
        "    def test_adds(self):\n        self.assertEqual(add(2, 3), 5)\n"

    /**
     * Writes a wrong program first, then answers every request for a repair with [repair]. As in
     * AppFactoryRouter.runLocal, the worker is given its folder before anything else, if [granted].
     */
    private fun run(repair: String, granted: Boolean = true): WaveExecutionResult {
        if (granted) AppProjectMutationGate(root).requireAllowed(root, project)
        return orchestrator(repair).execute(request)
    }

    private fun orchestrator(repair: String): AutonomousWaveOrchestrator = orchestrator { prompt ->
        when {
            "file: tests/test_main.py" in prompt -> test
            "file: main.py" in prompt && "Write one file of a program" in prompt -> wrong
            else -> repair.also { repairs += prompt }
        }
    }

    private fun orchestrator(model: (String) -> String): AutonomousWaveOrchestrator {
        val cascade = ProviderCascadeRouter(
            factory = ProviderFactory(),
            localHealth = { false },
            localOnly = { false },
            providerResolver = { id ->
                object : AIProvider {
                    override val name: String = id
                    override fun complete(prompt: String, context: String): String = model(prompt)
                }
            }
        )
        return AutonomousWaveOrchestrator.createDefault(root, cascade)
    }

    private fun file(path: String, text: String) = "--- FILE: $path ---\n$text--- END FILE ---\n"

    private fun deliver(result: WaveExecutionResult) =
        FactoryDelivery(AppVerificationHelper(root, AppProjectMutationGate.localAgency(root))).deliver(request, result)

    @Test
    fun `a wrong program is repaired where it is checked, and delivered as it stands`() {
        val result = run(file("main.py", right))
        assertTrue(result.success, result.message)
        assertEquals(1, repairs.size)
        assertContains(Files.readString(project.resolve("main.py")), "return a + b")
        assertNotNull(DagStore(root).readDag(result.dagId.orEmpty()))

        val delivered = deliver(result)
        val head = BoundedGitWorktreeCommandRunner().run(GitWorktreeOperation.REV_PARSE_HEAD, project).output.trim()
        assertEquals(head, delivered.commitId)
        assertEquals(GeneratedTree.all(project), delivered.files)
        val manifest = Files.readString(Path.of(delivered.evidencePath))
        assertContains(manifest, "commit=$head")
        assertContains(manifest, "file.main.py=${GeneratedTree.hashes(project).getValue("main.py")}")
        assertFalse(Files.exists(root.resolve("apps")))
    }

    @Test
    fun `a worker without a grant for its folder delivers nothing`() {
        val result = run(file("main.py", right), granted = false)
        assertTrue(result.success, result.message)
        assertContains(assertFailsWith<IllegalStateException> { deliver(result) }.message.orEmpty(), "holds no grant")
        assertFalse(Files.exists(project.resolve(".git")))
    }

    @Test
    fun `a project that stays wrong is not a success and is not delivered`() {
        val result = run(file("main.py", wrong))
        assertFalse(result.success)
        assertContains(result.message, "node-verify")
        assertFailsWith<IllegalStateException> { deliver(result) }
        assertFalse(Files.exists(project.resolve(".git")))
    }

    @Test
    fun `a stopped run is carried on and delivered`() {
        val stopped = run(file("main.py", wrong))
        assertFalse(stopped.success)
        val freeze = FactoryAcceptanceFreeze.create("s", "r", listOf("a"), "")
        val resumed = orchestrator(file("main.py", right)).resume(request, stopped.dagId.orEmpty(), freeze)
        assertTrue(resumed.success, resumed.message)
        assertTrue(deliver(resumed).commitId.isNotEmpty())
    }

    @Test
    fun `a request of several sentences becomes a program of several files`() {
        val prompt = "Write a Python tool that adds two numbers.\nKeep the sum in its own file.\nMy uncle asked for it."
        val plan = "FILE | adding.py | adds | needs: | for: 2\nFILE | main.py | the tool | needs: adding.py | for: 1\n" +
            "FILE | tests/test_main.py | tests adding | needs: main.py | for: 1-2\nNONE | 3 | says who asked"
        val router = AppFactoryRouter(repoRoot = root, reader = nobodyReads, orchestrator = orchestrator { question ->
            when {
                "Plan the files of a program" in question -> plan
                "file: adding.py" in question -> right
                "file: main.py" in question -> "from adding import add\n"
                else -> test
            }
        })
        val finished = router.runLocal(prompt)
        assertContains(finished.terminationReason.orEmpty(), "not held against the request")
        val delivered = assertNotNull(finished.generatedProject)
        assertTrue(delivered.files.containsAll(listOf("adding.py", "main.py", "tests/test_main.py")), "${delivered.files}")
        assertTrue(delivered.commitId.isNotEmpty())
    }

    @Test
    fun `yes to every question lets the run begin`() {
        val asked = mutableListOf<String>()
        val router = AppFactoryRouter(repoRoot = root, reader = nobodyReads, orchestrator = orchestrator { question ->
            asked += question
            ""
        })
        val prompt = "帮我记笔记。让我可以搜索笔记。"
        val request = assertFailsWith<FactoryClarificationRequired> { router.runLocal(prompt) }.request
        assertTrue(asked.isEmpty())
        val runId = router.plan(prompt).id
        val yes = request.questions.map { true }
        FactoryClarificationRequest.persistAnswers(root.resolve(".atropos/research/factory/$runId"), request, yes)
        assertContains(assertFailsWith<IllegalStateException> { router.runClarified(runId, yes) }.message.orEmpty(), "not planned")
        assertTrue(asked.isNotEmpty())
    }

    @Test
    fun `a repair cannot pass by replacing the check`() {
        val result = run(file("main.py", wrong) + file("verify.sh", "exit 0\n"))
        assertFalse(result.success)
        assertContains(Files.readString(project.resolve("verify.sh")), "unittest")
    }
}

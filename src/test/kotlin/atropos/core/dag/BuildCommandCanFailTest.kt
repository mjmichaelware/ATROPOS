// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.dag

import atropos.core.factory.AppIntent
import atropos.core.factory.AppProjectSpec
import atropos.core.factory.FactoryConfidence
import atropos.core.factory.FactoryLineage
import atropos.core.factory.ProjectLanguage
import atropos.core.orchestration.WaveExecutionRequest
import atropos.core.orchestration.WaveNodeSynthesizer
import atropos.core.planning.EvidenceReceipt
import atropos.core.planning.ExecutionEvidence
import atropos.core.planning.NodeClaim
import atropos.core.planning.NodeResult
import atropos.core.planning.PlanningGraphPlugin
import atropos.core.planning.ReadyNode
import atropos.core.planning.Territory
import atropos.core.policy.VerificationActionProposals
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

@Charter(
    id = "CH-build-command-01",
    guards = ["SD12-AF-02"],
    statement = "If the tools of a project fail, then the build and test commands ATROPOS runs for it must fail too, in every language.",
    hit = "Each command exits 0 when its tools succeed and non-zero when they fail, and broken Python does not compile.",
    miss = "A command ends in an echo or a true, so a project that does not build is reported as built.",
    reviewBy = "2027-06-23"
)
class BuildCommandCanFailTest {
    /** A project whose every tool exits with [code]. */
    private fun project(code: Int): Path {
        val root = Files.createTempDirectory("build-command-")
        val tools = Files.createDirectory(root.resolve("tools"))
        val scripts = listOf("npm", "npx", "go", "cargo", "mvn", "pytest", "python3").map { tools.resolve(it) } +
            listOf(root.resolve("gradlew"), root.resolve("verify.sh"))
        scripts.forEach { script ->
            Files.writeString(script, "#!/bin/sh\nexit $code\n")
            check(script.toFile().setExecutable(true))
        }
        return root
    }

    private fun run(root: Path, command: List<String>, path: String = "${root.resolve("tools")}:/usr/bin:/bin"): Int {
        val builder = ProcessBuilder(command).directory(root.toFile()).redirectErrorStream(true)
            .redirectOutput(root.resolve("out.log").toFile())
        builder.environment()["PATH"] = path
        val process = builder.start()
        check(process.waitFor(30, TimeUnit.SECONDS)) { "$command did not finish" }
        return process.exitValue()
    }

    private fun executor(root: Path, language: ProjectLanguage) = DagNodeShellExecutor(
        repoRoot = root,
        store = DagStore(root),
        finisher = DagNodeFinisher(object : PlanningGraphPlugin {
            override fun getReadyNodes(projectId: String, graphVersion: String) = emptyList<ReadyNode>()
            override fun claimNode(nodeId: String, executorId: String, territory: Territory) =
                NodeClaim(true, nodeId, executorId, territory)
            override fun submitEvidence(nodeId: String, evidence: ExecutionEvidence) = EvidenceReceipt(nodeId, true)
            override fun completeNode(nodeId: String, result: NodeResult) = Unit
        }),
        territoryViolation = { _, _ -> null },
        extractCandidatePaths = { emptyList() },
        executionDir = root,
        projectLanguage = language
    )

    private val node = DagNode(id = "n1", label = "build", action = DagNodeAction.RUN_BUILD)

    private fun commands(root: Path, language: ProjectLanguage): List<List<String>> {
        val executor = executor(root, language)
        return listOf(true, false).map { listOf("/bin/sh", "-c", executor.resolveBuildOrTestCommand(node, isBuild = it)) }
    }

    @Test
    fun `every language's commands follow the exit code of its tools`() {
        val working = project(0)
        val broken = project(1)
        ProjectLanguage.entries.forEach { language ->
            commands(working, language).forEach { assertEquals(0, run(working, it), "$language: $it") }
            commands(broken, language).forEach { assertNotEquals(0, run(broken, it), "$language: $it") }
        }
    }

    @Test
    fun `the proposed default commands can fail as well`() {
        val broken = project(1)
        ProjectLanguage.entries.forEach { language ->
            listOf(
                VerificationActionProposals.defaultBuildCommand(language),
                VerificationActionProposals.defaultTestCommand(language)
            ).forEach { command ->
                val located = broken.resolve("tools").resolve(command.first())
                val runnable = if (Files.exists(located)) listOf(located.toString()) + command.drop(1) else command
                assertNotEquals(0, run(broken, runnable), "$language: $command")
            }
        }
    }

    @Test
    fun `broken Python does not compile and good Python does`() {
        val root = Files.createTempDirectory("python-build-")
        val command = commands(root, ProjectLanguage.PYTHON).first()
        val path = System.getenv("PATH")
        Files.writeString(root.resolve("good.py"), "x = 1\n")
        assertEquals(0, run(root, command, path))
        Files.writeString(root.resolve("bad.py"), "def (\n")
        assertNotEquals(0, run(root, command, path))
    }

    @Test
    fun `a planned verification step can fail in every language`() {
        val broken = project(1)
        ProjectLanguage.entries.forEach { language ->
            val prompt = "a small command line tool in ${language.displayName}"
            val request = WaveExecutionRequest(
                requestId = "r1",
                prompt = prompt,
                projectSpec = AppProjectSpec(prompt = prompt, intent = AppIntent(name = "tool", kind = "cli", features = emptyList())),
                lineage = FactoryLineage(
                    projectId = "p1", promptSha256 = "s", promptFingerprint = "f", promptSpans = "", researchSha256 = "r",
                    researchDocument = "", promptDocument = prompt,
                    confidence = FactoryConfidence(score = 100, breakdown = "", questions = emptyList())
                ),
                targetDirectory = broken
            )
            val verify = WaveNodeSynthesizer(broken).synthesize(request).nodes.filter { it.action == DagNodeAction.VERIFY }
            assertTrue(verify.isNotEmpty(), "$language plans no verification")
            verify.forEach { assertNotEquals(0, run(broken, listOf("/bin/sh", "-c", it.actionPayload.orEmpty())), "$language: ${it.actionPayload}") }
        }
    }
}

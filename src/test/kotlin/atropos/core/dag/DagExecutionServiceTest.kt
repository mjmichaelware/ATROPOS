package atropos.core.dag

import atropos.core.ApiKeys
import atropos.core.AtroposConfig
import atropos.core.LakehouseConfig
import atropos.core.RuntimeConfig
import atropos.core.agent.AgentAskContextOverride
import atropos.core.agent.AgentContextCollector
import atropos.core.agent.AgentRunResult
import atropos.core.agent.AgentService
import atropos.core.memory.LocalMemoryStore
import atropos.core.planning.EvidenceReceipt
import atropos.core.planning.ExecutionEvidence
import atropos.core.planning.NodeClaim
import atropos.core.planning.NodeResult
import atropos.core.planning.PlanningGraphPlugin
import atropos.core.planning.ReadyNode
import atropos.core.planning.StepEvidenceLog
import atropos.core.planning.Territory
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@Charter(
    id = "CH-step-runner-01",
    guards = ["SD12-AF-02"],
    statement = "If a step says it runs a command, then the step is complete only when that command really ran on the code as it is now and ended well.",
    hit = "A failing command fails its step, a passing one is stored complete with its output, and uncommitted code is what gets tested.",
    miss = "A step is reported complete because a script was written for it, or because the last commit was tested instead of the current code.",
    reviewBy = "2027-06-23"
)
class DagExecutionServiceTest {
    @Test
    fun evaluateNode_executes_only_the_selected_ready_node() {
        val repoRoot = project()
        val now = Instant.parse("2026-07-27T09:00:00Z")
        val service = DagExecutionService(repoRoot = repoRoot)
        val dag = service.createDag(
            label = "single node execution",
            nodes = listOf(
                node("n1", now),
                node("n2", now)
            )
        )

        val result = service.evaluateNode(dag.id, "n1")
        val reloaded = service.readDag(dag.id) ?: error("missing DAG")

        assertTrue(result.ok, result.message)
        assertEquals(DagNodeState.COMPLETE, reloaded.findNode("n1")?.state)
        assertEquals(DagNodeState.READY, reloaded.findNode("n2")?.state)
        assertTrue(reloaded.findNode("n1")?.result.orEmpty().contains("Main.kt"), "the command's output is its result")
        assertNull(StepEvidenceLog(repoRoot).problem("n1"))
    }

    @Test
    fun a_command_that_fails_fails_its_step() {
        val repoRoot = project()
        val service = DagExecutionService(repoRoot = repoRoot)
        for (action in listOf(DagNodeAction.RUN_COMMAND, DagNodeAction.RUN_TEST, DagNodeAction.VERIFY, DagNodeAction.COMPILE_GATE)) {
            val id = "fails-${action.name.lowercase().replace('_', '-')}"
            val dag = service.createDag(id, listOf(node(id, Instant.now(), action = action, command = "grep -q absent $MAIN")))

            val result = service.evaluateNode(dag.id, id)

            assertFalse(result.ok, "$action: ${result.message}")
            assertEquals(DagNodeState.FAILED, service.readNode(id)?.state, "$action")
            assertNotNull(StepEvidenceLog(repoRoot).problem(id), "$action")
        }
    }

    @Test
    fun work_not_yet_committed_is_what_gets_tested() {
        val repoRoot = project()
        val service = DagExecutionService(repoRoot = repoRoot)
        val dag = service.createDag(
            "uncommitted",
            listOf("before", "after").map { id ->
                node(id, Instant.now(), action = DagNodeAction.VERIFY, command = "grep -qx fun.main...{} $MAIN")
            }
        )

        val before = service.evaluateNode(dag.id, "before")
        Files.writeString(repoRoot.resolve(MAIN), "fun main() { println(1) }\n")
        val after = service.evaluateNode(dag.id, "after")

        assertTrue(before.ok, before.message)
        assertFalse(after.ok, "the last commit was tested instead of the changed file")
    }

    @Test
    fun a_command_hands_back_only_the_files_it_declared() {
        val repoRoot = project()
        val service = DagExecutionService(repoRoot = repoRoot)
        val copy = "src/main/kotlin/atropos/Copy.kt"
        val stray = "src/main/kotlin/atropos/Stray.kt"
        val dag = service.createDag(
            "outputs",
            listOf(
                node("declared", Instant.now(), command = "cp $MAIN $copy", outputs = listOf(copy)),
                node("undeclared", Instant.now(), command = "cp $MAIN $stray"),
                node("missing", Instant.now(), command = "ls src/main/kotlin/atropos", outputs = listOf("src/main/kotlin/atropos/Never.kt"))
            )
        )

        val declared = service.evaluateNode(dag.id, "declared")
        val undeclared = service.evaluateNode(dag.id, "undeclared")
        val missing = service.evaluateNode(dag.id, "missing")

        assertTrue(declared.ok, declared.message)
        assertEquals("fun main() {}\n", Files.readString(repoRoot.resolve(copy)))
        assertTrue(undeclared.message.contains("1 undeclared change(s) were discarded: $stray"), undeclared.message)
        assertFalse(Files.exists(repoRoot.resolve(stray)))
        assertFalse(missing.ok)
        assertTrue(missing.message.contains("did not leave: src/main/kotlin/atropos/Never.kt"), missing.message)
    }

    @Test
    fun a_whole_graph_runs_in_order_and_ends_when_a_step_fails() {
        val repoRoot = project()
        val service = DagExecutionService(repoRoot = repoRoot)
        val now = Instant.now()
        val good = service.createDag("good", listOf(node("g1", now), node("g2", now, dependencies = listOf("g1"))))
        val bad = service.createDag(
            "bad",
            listOf(node("b1", now, command = "grep -q absent $MAIN"), node("b2", now, dependencies = listOf("b1")), node("b3", now))
        )

        val passed = service.evaluateDag(good.id)
        val stopped = service.evaluateDag(bad.id)

        assertTrue(passed.ok, passed.message)
        assertEquals(listOf("g1", "g2"), passed.nodeResults.orEmpty().map { it.nodeId })
        assertFalse(stopped.ok)
        assertEquals(1, stopped.failedNodes)
        assertEquals(DagNodeState.COMPLETE, service.readNode("b3")?.state)
        assertNotEquals(DagNodeState.COMPLETE, service.readNode("b2")?.state)
    }

    @Test
    fun a_step_without_an_isolated_copy_does_not_run() {
        val repoRoot = Files.createTempDirectory("atropos-dag-no-git-")
        val service = DagExecutionService(repoRoot = repoRoot)
        val dag = service.createDag("no git", listOf(node("n1", Instant.now())))

        val result = service.evaluateNode(dag.id, "n1")

        assertFalse(result.ok)
        assertTrue(result.message.contains("no isolated copy to run in"), result.message)
    }

    @Test
    fun evaluateNode_refuses_a_selected_node_that_is_not_ready() {
        val repoRoot = Files.createTempDirectory("atropos-dag-single-node-not-ready-")
        Files.createDirectories(repoRoot.resolve("src/main/kotlin/atropos"))
        val now = Instant.parse("2026-07-27T09:05:00Z")
        val service = DagExecutionService(repoRoot = repoRoot)
        val dag = service.createDag(
            label = "single node dependency",
            nodes = listOf(
                node("dep", now),
                node("child", now, dependencies = listOf("dep"))
            )
        )

        val result = service.evaluateNode(dag.id, "child")

        assertTrue(!result.ok)
        assertEquals(DagNodeState.PENDING, result.state)
        assertTrue(result.message.contains("not ready"), result.message)
    }

    @Test
    fun provider_call_node_degrades_to_typed_block_when_no_attested_provider_result_exists() {
        val repoRoot = Files.createTempDirectory("atropos-dag-provider-degraded-")
        Files.createDirectories(repoRoot.resolve("src/main/kotlin/atropos"))
        Files.writeString(repoRoot.resolve("src/main/kotlin/atropos/Main.kt"), "fun main() {}\n")
        val now = Instant.parse("2026-07-27T09:08:00Z")
        val config = AtroposConfig(
            keys = ApiKeys(groq = "", openai = "", anthropic = "", xai = ""),
            lakehouse = LakehouseConfig(
                mountPath = repoRoot.resolve("lakehouse").toString(),
                dbPath = repoRoot.resolve("lakehouse/vector_storage.db").toString()
            ),
            runtime = RuntimeConfig(defaultProvider = "groq", temperature = 0.2)
        )
        val service = DagExecutionService(config = config, repoRoot = repoRoot)
        val dag = service.createDag(
            label = "provider degraded",
            nodes = listOf(
                DagNode(
                    id = "provider-node",
                    label = "provider advisory",
                    action = DagNodeAction.PROVIDER_CALL,
                    actionPayload = "inspect ATROPOS state",
                    createdAt = now,
                    updatedAt = now,
                    metaFile = java.nio.file.Path.of("unused")
                )
            )
        )

        val result = service.evaluateNode(dag.id, "provider-node")
        val reloaded = service.readDag(dag.id) ?: error("missing DAG")

        assertTrue(!result.ok)
        assertEquals(DagNodeState.BLOCKED, result.state)
        assertTrue(result.message.contains("degraded") || result.message.contains("fallback"), result.message)
        assertEquals(DagNodeState.BLOCKED, reloaded.findNode("provider-node")?.state)
    }

    @Test
    fun provider_call_node_attaches_source_pack_and_node_envelope_to_provider_ask() {
        val repoRoot = Files.createTempDirectory("atropos-dag-provider-context-")
        val territory = "src/main/kotlin/atropos/core/agent"
        Files.createDirectories(repoRoot.resolve(territory))
        Files.writeString(
            repoRoot.resolve("$territory/SelfHostCradleRuntimeState.kt"),
            "package atropos.core.agent\n\nobject SelfHostCradleRuntimeState\n"
        )
        val now = Instant.parse("2026-07-27T09:12:00Z")
        val config = AtroposConfig(
            keys = ApiKeys(groq = "", openai = "", anthropic = "", xai = ""),
            lakehouse = LakehouseConfig(
                mountPath = repoRoot.resolve("lakehouse").toString(),
                dbPath = repoRoot.resolve("lakehouse/vector_storage.db").toString()
            ),
            runtime = RuntimeConfig(defaultProvider = "groq", temperature = 0.2)
        )
        val store = DagStore(repoRoot)
        val dag = store.createDag(
            label = "provider context",
            nodes = listOf(
                DagNode(
                    id = "provider-node",
                    label = "provider advisory",
                    territory = listOf(territory),
                    action = DagNodeAction.PROVIDER_CALL,
                    actionPayload = "inspect the self-host runtime state",
                    createdAt = now,
                    updatedAt = now,
                    metaFile = java.nio.file.Path.of("unused")
                )
            )
        )
        val original = dag.findNode("provider-node") ?: error("missing provider node")
        var capturedProvider = ""
        var capturedTask = ""
        var capturedOverride: AgentAskContextOverride? = null
        val executor = DagProviderNodeExecutor(
            repoRoot = repoRoot,
            agentService = AgentService(config = config, collector = AgentContextCollector(repoRoot = repoRoot)),
            memoryStore = LocalMemoryStore(repoRoot.resolve(".atropos/memory").toFile()),
            finisher = DagNodeFinisher(FakePlanningGraphPlugin()),
            askProvider = { provider, task, override ->
                capturedProvider = provider
                capturedTask = task
                capturedOverride = override
                AgentRunResult(
                    providerName = provider,
                    answerText = "attested advisory",
                    contextByteCount = override.byteCount,
                    contextAttested = true,
                    sourcePackId = override.sourcePackId,
                    fetchReceiptId = override.fetchReceiptId
                )
            }
        )

        val result = executor.execute(original, original, store)
        val override = assertNotNull(capturedOverride)

        assertTrue(result.ok, result.message)
        assertTrue(result.result?.contains("sourcePack=${override.sourcePackId}") == true, result.result ?: "missing result")
        assertTrue(result.result?.contains("fetchReceipt=${override.fetchReceiptId}") == true, result.result ?: "missing result")
        assertEquals("groq", capturedProvider)
        assertEquals("inspect the self-host runtime state", capturedTask)
        assertEquals("provider-node", override.envelope.nodeId)
        assertEquals(dag.id, override.envelope.dagId)
        assertEquals(listOf(territory), override.envelope.assignedTerritory)
        assertEquals("self_host_provider_advisory_v1", override.envelope.activePolicy)
        assertTrue(override.sourcePackId?.startsWith("pack-") == true, override.sourcePackId ?: "missing pack")
        assertTrue(override.fetchReceiptId?.startsWith("fetch-") == true, override.fetchReceiptId ?: "missing fetch")
        assertTrue(override.contextText.contains("SOURCE_PACK_ID=${override.sourcePackId}"), override.contextText)
        assertTrue(override.contextText.contains("FILE $territory/SelfHostCradleRuntimeState.kt"), override.contextText)
    }

    @Test
    fun file_mutation_node_refuses_empty_content() {
        val repoRoot = Files.createTempDirectory("atropos-dag-file-empty-")
        val now = Instant.parse("2026-07-27T09:20:00Z")
        val service = DagExecutionService(repoRoot = repoRoot)
        val dag = service.createDag(
            label = "empty file mutation",
            nodes = listOf(
                DagNode(
                    id = "empty-file-node",
                    label = "empty file node",
                    territory = listOf("src/main/kotlin/atropos"),
                    action = DagNodeAction.CREATE_FILE,
                    actionPayload = "src/main/kotlin/atropos/Empty.kt::   ",
                    createdAt = now,
                    updatedAt = now,
                    metaFile = java.nio.file.Path.of("unused")
                )
            )
        )

        val result = service.evaluateNode(dag.id, "empty-file-node")

        assertTrue(!result.ok)
        assertEquals(DagNodeState.FAILED, result.state)
        assertTrue(result.message.contains("empty content"), result.message)
        assertTrue(!Files.exists(repoRoot.resolve("src/main/kotlin/atropos/Empty.kt")))
    }

    @Test
    fun a_file_step_writes_in_its_own_project_and_nowhere_protected() {
        val repoRoot = project()
        val service = DagExecutionService(repoRoot = repoRoot)
        fun write(id: String, folder: String, file: String): DagNodeExecutionResult {
            val step = node(id, Instant.now(), action = DagNodeAction.CREATE_FILE, command = "$folder/$file::hello", outputs = emptyList())
            return service.evaluateNode(service.createDag(id, listOf(step.copy(territory = listOf(folder)))).id, id)
        }

        val written = write("writes", "docs/notes", "New.md")
        Files.createSymbolicLink(repoRoot.resolve("docs/hooks"), repoRoot.resolve(".git/hooks"))
        val hook = write("hook", "docs", "hooks/pre-commit")

        assertTrue(written.ok, written.message)
        assertEquals("hello\n", Files.readString(repoRoot.resolve("docs/notes/New.md")))
        assertFalse(hook.ok)
        assertTrue(hook.message.contains("protected path"), hook.message)
        assertFalse(Files.exists(repoRoot.resolve(".git/hooks/pre-commit")))
    }

    @Test
    fun shell_node_refuses_git_push_before_process_start() {
        val repoRoot = Files.createTempDirectory("atropos-dag-shell-policy-")
        val now = Instant.parse("2026-07-27T09:30:00Z")
        val store = DagStore(repoRoot)
        val dag = store.createDag(
            label = "shell policy",
            nodes = listOf(
                DagNode(
                    id = "push-node",
                    label = "forbidden push",
                    territory = listOf("src/main/kotlin/atropos"),
                    action = DagNodeAction.RUN_COMMAND,
                    actionPayload = "git push origin main",
                    createdAt = now,
                    updatedAt = now,
                    metaFile = java.nio.file.Path.of("unused")
                )
            )
        )
        val original = dag.findNode("push-node") ?: error("missing push node")
        val executor = DagNodeShellExecutor(
            repoRoot = repoRoot,
            store = store,
            finisher = DagNodeFinisher(FakePlanningGraphPlugin()),
            territoryViolation = { _, _ -> null },
            extractCandidatePaths = { emptyList() }
        )

        val result = executor.runCommand(original, original)

        assertTrue(!result.ok)
        assertEquals(DagNodeState.FAILED, result.state)
        assertTrue(result.message.contains("refused by policy"), result.message)
    }

    /** A committed project with one source file. */
    private fun project(): Path {
        val root = Files.createTempDirectory("atropos-dag-project-")
        Files.createDirectories(root.resolve(MAIN).parent)
        Files.writeString(root.resolve(MAIN), "fun main() {}\n")
        listOf(
            listOf("init", "-q"),
            listOf("add", "."),
            listOf("-c", "user.name=ATROPOS Test", "-c", "user.email=atropos@example.invalid", "commit", "-q", "-m", "initial")
        ).forEach { arguments ->
            val git = ProcessBuilder(listOf("git") + arguments).directory(root.toFile()).redirectErrorStream(true).start()
            val output = git.inputStream.bufferedReader().readText()
            check(git.waitFor() == 0) { "git ${arguments.first()} failed: $output" }
        }
        return root
    }

    private fun node(
        id: String,
        now: Instant,
        dependencies: List<String> = emptyList(),
        action: DagNodeAction = DagNodeAction.RUN_COMMAND,
        command: String = "ls src/main/kotlin/atropos",
        outputs: List<String> = listOf(MAIN)
    ): DagNode = DagNode(
        id = id,
        label = id,
        dependencies = dependencies,
        territory = listOf("src/main/kotlin/atropos"),
        action = action,
        actionPayload = command,
        expectedOutputs = outputs,
        createdAt = now,
        updatedAt = now,
        metaFile = java.nio.file.Path.of("unused")
    )

    private companion object {
        const val MAIN = "src/main/kotlin/atropos/Main.kt"
    }

    private class FakePlanningGraphPlugin : PlanningGraphPlugin {
        override fun getReadyNodes(projectId: String, graphVersion: String): List<ReadyNode> = emptyList()
        override fun claimNode(nodeId: String, executorId: String, territory: Territory): NodeClaim =
            NodeClaim(true, nodeId, executorId, territory)

        override fun submitEvidence(nodeId: String, evidence: ExecutionEvidence): EvidenceReceipt =
            EvidenceReceipt(nodeId, true)

        override fun completeNode(nodeId: String, result: NodeResult) = Unit
    }
}

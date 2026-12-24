package atropos.core.agent

import atropos.core.thinking.Narrate
import atropos.core.dag.DagDefinition
import atropos.core.dag.DagExecutionService
import atropos.core.dag.DagNode
import atropos.core.dag.DagNodeAction
import atropos.core.dag.OrderWithoutCircles
import atropos.core.specgraph.FoundAtom
import java.nio.charset.StandardCharsets
import java.nio.file.Path
import java.security.MessageDigest
import java.time.Instant

/**
 * The DAG a self-host goal runs against.
 *
 * There are two, and which one a run gets is decided by whether the operator
 * named a document:
 *
 * - **The document graph.** One node per atom the operator's specification
 *   states. This is the one the engine exists for and the one that was missing:
 *   the run used to get the cradle graph below whatever was attached, so
 *   "ATROPOS, build yourself from this" meant "ATROPOS, write one marker file".
 * - **The cradle graph.** Three nodes that prove the run chain itself works --
 *   probe the tree, write a marker, write its test. It is the right answer for
 *   a goal that names no document, and only for that one: a document nobody
 *   could read stops the goal instead.
 *
 * Both are built through [DagExecutionService.createDag]. There is one DAG
 * system (AGENTS.md 0.7); this decides what goes in it.
 */
class SelfHostBootstrapDagFactory(
    private val repoRoot: Path,
    private val dagService: DagExecutionService,
    private val clock: () -> Instant,
    private val documentPlan: SelfHostDocumentPlan = SelfHostDocumentPlan(repoRoot)
) {
    fun fingerprint(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return digest.take(16)
    }

    fun create(record: GoalRunRecord, phase: String): DagDefinition {
        documentGraph(record, phase)?.let { return it }
        return cradleGraph(record, phase)
    }

    /**
     * One node per atom of the document the goal names.
     *
     * Nodes are [DagNodeAction.PROVIDER_CALL] rather than EDIT_FILE: an atom
     * states work in the document's own words, and there is no deterministic
     * file content to write for it the way there is for the cradle marker.
     * Turning a stated obligation into a diff is a provider's job, and the node
     * carries the statement verbatim so the provider is asked the document's
     * question rather than a paraphrase of it.
     */
    private fun documentGraph(record: GoalRunRecord, phase: String): DagDefinition? {
        val plan = documentPlan.atomize(record.id, record.task) ?: return null

        val now = clock()
        // One node id per atom, by position.
        //
        // Keyed by position and not by atom id, because two atoms carrying the
        // same id would collapse to one entry in a map and the graph would
        // come back one node short of the document -- silently, and only
        // visible by counting. An end-to-end run produced 389 nodes from 390
        // atoms for exactly that reason.
        val nodeIdAt = plan.atoms.indices.map { index ->
            "${record.id}-atom-${(index + 1).toString().padStart(ATOM_INDEX_CELLS, '0')}"
        }
        // A cycle on a device is a run that never ends. Every need the document
        // states is kept unless it would close one, whichever way round the
        // document puts the two; a repeated id means the atom that had it first.
        val before = OrderWithoutCircles.among(plan.atoms.map { it.id }, plan.atoms.map { it.dependencies })

        val nodes = plan.atoms.mapIndexed { index, atom ->
            val nodeId = nodeIdAt[index]
            Narrate.plan.item(index + 1, plan.atoms.size, atom.id, atom.statement.take(90))
            DagNode(
                id = nodeId,
                label = atom.statement.take(DAG_LABEL_CELLS).ifBlank { "atom ${index + 1}" },
                dependencies = before[index].map(nodeIdAt::get),
                territory = atom.territory.ifEmpty { DEFAULT_TERRITORY },
                action = DagNodeAction.PROVIDER_CALL,
                actionPayload = atom.statement,
                createdAt = now,
                updatedAt = now,
                metaFile = repoRoot.resolve(".atropos/dag/$nodeId.meta")
            )
        }

        Narrate.plan.headlineCount("DAG nodes from ${plan.label}", nodes.size)
        Narrate.plan.counted("edges between them", nodes.sumOf { it.dependencies.size })

        return dagService.createDag(
            label = "$FROM_DOCUMENT $phase from ${plan.label}: ${nodes.size} atoms",
            projectId = "atropos-self-host",
            nodes = nodes
        )
    }

    /** The next round of a goal: one step for each demand of its document that is still open after [done]. */
    fun openDemands(record: GoalRunRecord, label: String, open: List<FoundAtom>, done: DagDefinition): DagDefinition {
        val now = clock()
        val round = fingerprint(done.id).take(ROUND_CELLS)
        val nodes = open.take(SelfHostDocumentPlan.DEFAULT_MAXIMUM_ATOMS).mapIndexed { index, demand ->
            val nodeId = "${record.id}-open-$round-${(index + 1).toString().padStart(ATOM_INDEX_CELLS, '0')}"
            DagNode(
                id = nodeId,
                label = demand.statement.take(DAG_LABEL_CELLS),
                territory = DEFAULT_TERRITORY,
                action = DagNodeAction.PROVIDER_CALL,
                actionPayload = buildString {
                    append(demand.statement)
                    append("\n\nThis was held against the repository and is still ${demand.state}. ${demand.why}".trimEnd())
                    demand.sights.distinct().forEach { append("\n${it.path}:${it.lines}  ${it.words}") }
                },
                createdAt = now,
                updatedAt = now,
                metaFile = repoRoot.resolve(".atropos/dag/$nodeId.meta")
            )
        }
        Narrate.plan.headlineCount("demands of $label still open", nodes.size, of = open.size)
        return dagService.createDag(
            label = "$FROM_DOCUMENT ${record.activePhase.orEmpty()} from $label: ${open.size} demands still open",
            projectId = "atropos-self-host",
            nodes = nodes
        )
    }

    private fun cradleGraph(record: GoalRunRecord, phase: String): DagDefinition {
        val now = clock()
        val probeId = "${record.id}-identity-probe"
        val markerId = "${record.id}-source-marker"
        val testId = "${record.id}-source-marker-test"
        val markerPath = SelfHostCradleSources.MARKER_PATH
        val testPath = SelfHostCradleSources.TEST_PATH
        val markerContent = SelfHostCradleSources.marker(record.id, phase)
        val testContent = SelfHostCradleSources.test(record.id, phase)
        return dagService.createDag(
            label = "self-host bootstrap phase $phase: ${record.task.take(80)}",
            projectId = "atropos-self-host",
            nodes = listOf(
                DagNode(
                    id = probeId,
                    label = "ATROPOS cradle verification probe",
                    territory = listOf("src/main/kotlin/atropos", "src/test/kotlin/atropos"),
                    action = DagNodeAction.VERIFY,
                    actionPayload = "git status --short -- src/main/kotlin/atropos src/test/kotlin/atropos",
                    expectedOutputs = listOf("src/main/kotlin/atropos/Main.kt"),
                    optionalChecks = setOf("Focused Tests"),
                    createdAt = now,
                    updatedAt = now,
                    metaFile = repoRoot.resolve(".atropos/dag/$probeId.meta")
                ),
                DagNode(
                    id = markerId,
                    label = "ATROPOS deterministic self-host source marker",
                    dependencies = listOf(probeId),
                    territory = listOf("src/main/kotlin/atropos/core/agent"),
                    action = DagNodeAction.EDIT_FILE,
                    actionPayload = "$markerPath::$markerContent",
                    expectedOutputs = listOf(markerPath),
                    optionalChecks = setOf("Focused Tests"),
                    createdAt = now,
                    updatedAt = now,
                    metaFile = repoRoot.resolve(".atropos/dag/$markerId.meta")
                ),
                DagNode(
                    id = testId,
                    label = "SelfHostCradleRuntimeStateTest",
                    dependencies = listOf(markerId),
                    territory = listOf(
                        "src/main/kotlin/atropos/core/agent",
                        "src/test/kotlin/atropos/core/agent"
                    ),
                    action = DagNodeAction.CREATE_FILE,
                    actionPayload = "$testPath::$testContent",
                    expectedOutputs = listOf(testPath),
                    createdAt = now,
                    updatedAt = now,
                    metaFile = repoRoot.resolve(".atropos/dag/$testId.meta")
                )
            )
        )
    }

    companion object {
        private const val FROM_DOCUMENT = "self-host phase"

        /** Whether the steps of [dag] were read out of a document. */
        fun isFromDocument(dag: DagDefinition): Boolean = dag.label.startsWith(FROM_DOCUMENT)

        /** Zero-padded so node ids sort in document order as strings. */
        private const val ATOM_INDEX_CELLS = 4
        private const val ROUND_CELLS = 6

        /** A DAG label is a line in a list, not the atom's whole statement. */
        private const val DAG_LABEL_CELLS = 120

        /**
         * Where a node may write when its atom named no files.
         *
         * The engine's own source, matching the cradle graph's probe. Territory
         * is a bound and not a hint, so an atom that states no paths gets the
         * narrowest useful one rather than the repository.
         */
        private val DEFAULT_TERRITORY = listOf(
            "src/main/kotlin/atropos",
            "src/test/kotlin/atropos"
        )
    }
}

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.factory

import atropos.core.dag.DagNode
import atropos.core.dag.DagStore
import atropos.core.dag.DagWorktreeCommandRunner
import atropos.core.orchestration.RepairBrief
import atropos.core.policy.BoundedAgencyGate
import atropos.core.policy.ExecutionPolicyEngine
import atropos.core.provider.AdversarialResponseNormalizer
import atropos.core.worktree.IsolatedWorktreeService
import java.nio.file.Files
import java.nio.file.Path

data class HeuristicRepairOutcome(
    val repaired: Boolean,
    val ruleApplied: String?,
    val patchedFiles: List<String>
)

/**
 * Repairs of Python programs that need nobody to think. Each is tried on a copy, and reaches the
 * project only when the project's own check passes there. A test is never changed.
 *
 * @param check runs the failed step in the given copy.
 */
class DeterministicHeuristicRepairEngine(private val check: (DagNode, Path) -> Boolean) {
    private val normalizer = AdversarialResponseNormalizer()

    fun attemptDeterministicRepair(targetDir: Path, failedNode: DagNode, errorLog: String): HeuristicRepairOutcome {
        val sources = GeneratedTree.files(targetDir).filter { it.endsWith(".py") }.associateWith { Files.readString(targetDir.resolve(it)) }
        val editable = sources.filterKeys { !RepairBrief.isTest(it) }
        val rules = sequenceOf(
            "RULE_SYNTAX" to { parsable(editable) },
            "RULE_MISSING_INIT_PY" to { packageMarkers(sources.keys) },
            "RULE_MISSING_STDLIB_IMPORT" to { missingImport(editable, errorLog) }
        )
        for ((rule, propose) in rules) {
            val changes = propose()
            if (changes.isEmpty() || !passes(targetDir, failedNode, changes)) continue
            write(targetDir, changes)
            return HeuristicRepairOutcome(true, rule, changes.keys.toList())
        }
        return HeuristicRepairOutcome(false, null, emptyList())
    }

    /** The files Python cannot read, in the first form of them that it can. */
    private fun parsable(sources: Map<String, String>): Map<String, String> = sources.mapNotNull { (path, source) ->
        val found = normalizer.validateSyntax(path, source)
        if (found.valid) return@mapNotNull null
        listOfNotNull(
            source.replace("\\\"", "\"").replace("\\'", "'"),
            source.replace(SPACE_AFTER_CONTINUATION, "\\\\"),
            withColon(source, LINE.findAll(found.violations.joinToString("\n")).lastOrNull()?.groupValues?.get(1)?.toIntOrNull())
        ).firstOrNull { normalizer.validateSyntax(path, it).valid }?.let { path to it }
    }.toMap()

    private fun withColon(source: String, line: Int?): String? {
        val lines = source.split('\n').toMutableList()
        val statement = line?.let { lines.getOrNull(it - 1) } ?: return null
        if (!BLOCK.containsMatchIn(statement)) return null
        lines[line - 1] = statement.trimEnd() + ":"
        return lines.joinToString("\n")
    }

    private fun packageMarkers(paths: Set<String>): Map<String, String> =
        paths.map { it.substringBeforeLast('/', "") }.filter { it.isNotEmpty() }.distinct().map { "$it/__init__.py" }
            .filter { it !in paths }.associateWith { "# package marker\n" }

    private fun missingImport(sources: Map<String, String>, errorLog: String): Map<String, String> {
        val module = UNDEFINED.find(errorLog)?.groupValues?.get(1)?.takeIf { it in STDLIB } ?: return emptyMap()
        val named = TRACED.findAll(errorLog).map { it.groupValues[1].replace('\\', '/') }.toList()
        val path = sources.keys.lastOrNull { file -> named.any { it == file || it.endsWith("/$file") } } ?: return emptyMap()
        val lines = sources.getValue(path).split('\n')
        val top = lines.indexOfLast { it.startsWith("from __future__") }.takeIf { it >= 0 } ?: (lines.indexOfFirst { !it.startsWith("#") } - 1)
        return mapOf(path to (lines.take(top + 1) + "import $module" + lines.drop(top + 1)).joinToString("\n"))
    }

    private fun passes(project: Path, step: DagNode, changes: Map<String, String>): Boolean {
        val copy = project.resolve(".atropos/staging/repair-${step.id}")
        copy.toFile().deleteRecursively()
        return try {
            GeneratedTree.all(project).forEach { path ->
                Files.createDirectories(copy.resolve(path).parent)
                Files.copy(project.resolve(path), copy.resolve(path))
            }
            write(copy, changes)
            check(step, copy)
        } finally {
            copy.toFile().deleteRecursively()
        }
    }

    private fun write(root: Path, changes: Map<String, String>) = changes.forEach { (path, source) ->
        Files.writeString(root.resolve(path), source)
    }

    companion object {
        private val SPACE_AFTER_CONTINUATION = Regex("""\\[ \t]+$""", RegexOption.MULTILINE)
        private val LINE = Regex("""line (\d+)""")
        private val BLOCK = Regex("""^\s*(async |def |class |if |elif |else\b|for |while |try\b|except\b|finally\b|with )""")
        private val UNDEFINED = Regex("""NameError: name '(\w+)' is not defined""")
        private val TRACED = Regex("""File "([^"]+\.py)", line \d+""")
        private val STDLIB = setOf(
            "os", "sys", "json", "re", "math", "time", "datetime", "pathlib", "typing", "subprocess", "unittest",
            "collections", "itertools", "functools", "shutil", "tempfile", "copy", "random", "logging", "traceback",
            "io", "csv", "hashlib", "urllib", "socket", "threading", "multiprocessing", "uuid", "base64", "contextlib"
        )

        /** Checks a copy the way the step itself is run: past the policy gate, and bounded. */
        fun forProject(repoRoot: Path, dagStore: DagStore): DeterministicHeuristicRepairEngine {
            val commands = DagWorktreeCommandRunner(
                repoRoot, dagStore, IsolatedWorktreeService(repoRoot), BoundedAgencyGate(ExecutionPolicyEngine(repoRoot))
            )
            return DeterministicHeuristicRepairEngine { step, copy ->
                // Running a step records it as running. This was only a trial of it.
                try { commands.runIn(step, copy).ok } finally { dagStore.writeNode(step) }
            }
        }
    }
}

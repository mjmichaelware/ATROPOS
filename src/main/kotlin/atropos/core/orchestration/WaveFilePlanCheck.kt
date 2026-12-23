/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.orchestration

import atropos.core.dag.DagNode
import atropos.core.dag.DagNodeAction
import atropos.core.factory.ProjectEntryFiles
import atropos.core.planning.InternalReadinessCalculator
import java.nio.file.Path

/**
 * What is wrong with a plan, in words its author can act on. Whether a purpose is a good one cannot
 * be decided here; whether every passage has an answer and the files can be written in order can.
 */
object WaveFilePlanCheck {
    private val RESERVED = setOf(".git", ".atropos", "verify.sh")

    /**
     * @param passages the passages that have to be answered for by now.
     * @param entry the files the project's check starts from; null while more of the plan is still to come.
     */
    fun problems(plan: WaveFilePlan, passages: Set<Int>, entry: ProjectEntryFiles?): List<String> = buildList {
        plan.unreadable.forEach { add("this line does not follow the format: $it") }
        if (plan.unreadable.any { it.startsWith("FILE") }) {
            add("a FILE line has five parts; the fourth is 'needs:' and the paths, the last is 'for:' and the passage numbers, as in 'for: 1-3, 5'")
        }
        if (plan.unreadable.any { it.startsWith("NONE") }) add("a NONE line has three parts; the second is only passage numbers, as in '4, 6-7'")
        plan.nothingToBuild.filterValues { !isReason(it) }.keys.takeIf { it.isNotEmpty() }?.let {
            add("passages ${it.sorted().joinToString(", ")} are set aside without a reason; plan the files they ask for, or say what they are instead")
        }
        plan.files.forEach { file ->
            if (!isProjectPath(file.path)) add("'${file.path}' is not a file inside the project that you may write")
            if (file.purpose.isBlank()) add("'${file.path}' has no purpose")
        }
        val answered = plan.files.flatMap { it.passages }.toSet() + plan.nothingToBuild.keys
        (passages - answered).sorted().takeIf { it.isNotEmpty() }?.let { add("no line mentions passages ${it.joinToString(", ")}") }
        val paths = plan.files.map { it.path }.toSet()
        plan.files.forEach { file ->
            (file.needs - paths).forEach { add("'${file.path}' needs '$it', which is not planned") }
        }
        if (entry != null) listOf(entry.main, entry.test).filterNot(paths::contains).forEach { add("'$it' is missing; the check starts there") }
        if (isEmpty()) cycle(plan)?.let(::add)
    }

    /** The [passages] that neither a file nor a real reason answers. */
    fun open(plan: WaveFilePlan, passages: Set<Int>): Set<Int> =
        passages - plan.files.flatMap { it.passages }.toSet() - plan.nothingToBuild.filterValues(::isReason).keys

    private fun isReason(text: String): Boolean = text.isNotBlank() && !text.trimEnd('.').equals(WaveFilePlan.REASON, ignoreCase = true)

    fun isProjectPath(path: String): Boolean {
        val parts = path.split('/')
        return path.isNotBlank() && '\\' !in path && !path.endsWith("/") && !Path.of(path).isAbsolute &&
            parts.none { it.isBlank() || it == "." || it == ".." } && parts.first() !in RESERVED
    }

    private fun cycle(plan: WaveFilePlan): String? = runCatching {
        InternalReadinessCalculator().rejectCycles(
            plan.files.map { DagNode(id = it.path, label = it.purpose, action = DagNodeAction.CREATE_FILE, dependencies = it.needs) }
        )
    }.exceptionOrNull()?.let { "files need each other in a circle: ${it.message}" }
}

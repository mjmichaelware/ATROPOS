/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.orchestration

import atropos.core.util.CodeFenceExtractor
import java.nio.file.Path

/**
 * The same repair in small questions, for whoever could not follow the form of the large one:
 * first which file is at fault and why, then that file as it should be. What comes of it is
 * checked exactly like any other repair.
 */
class RepairSteps(private val model: WaveModel) {
    /** Null when nobody answered. */
    fun ask(project: Path, step: String, brief: RepairBrief, sentBack: String): RepairAnswer? {
        val named = (model.ask(brief.facts + WHERE + sentBack, "Finding the fault of $step") as? WaveAnswer.Text ?: return null).text
        val faults = FAULT.findAll(named).map { it.groupValues[1] to it.groupValues[2].trim() }.filter { it.first in brief.files }.toMap()
        if (faults.isEmpty()) return RepairAnswer.Unusable(listOf("it names no file of the program as the one at fault"))
        // Whether a test is wrong is not for the one who has to pass it. The program follows once the tests are settled.
        faults.filterKeys(RepairBrief::isTest).let { if (it.isNotEmpty()) return RepairAnswer.Dispute(it) }

        val (path, reason) = faults.entries.first()
        if (path !in brief.whole) return RepairAnswer.Unusable(listOf("'$path' is too long to be sent whole, so it can only be edited"))
        val question = "${brief.facts}\nThe fault is in $path: $reason\n\n" +
            "Write $path as it should be. Keep every line that has nothing to do with the fault.\n" +
            "Answer with the whole contents of $path and nothing else.\n"
        val source = CodeFenceExtractor.wholeFile((model.ask(question, "Repairing $path") as? WaveAnswer.Text ?: return null).text)
            ?: return RepairAnswer.Unusable(listOf("it did not contain the whole of '$path'"))
        return RepairAnswer.checked(mapOf(path to source), emptyList(), project)
    }

    private companion object {
        val FAULT = Regex("""(?m)^\W*(?:FAULT\W+)?([\w./-]+)`? *\| *(\S.*)$""")
        val WHERE = """
            |
            |Which file is at fault? Read what the check said and find the line that causes it. That line can be in the program or in a test:
            |- The program is at fault when it does something else than what was asked for.
            |- A test is at fault when it demands something that was not asked for, or when it does not work itself, for example because it uses a name it never imports.
            |Do not repair anything yet. Answer only with one line for each file at fault, nothing else:
            |FAULT | path of the file | what is wrong in it
            |""".trimMargin()
    }
}

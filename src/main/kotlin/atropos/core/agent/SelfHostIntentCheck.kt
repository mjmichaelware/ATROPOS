/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.agent

import atropos.core.dag.DagDefinition
import atropos.core.specgraph.CompletionReport
import atropos.core.specgraph.DocumentNotRead
import atropos.core.specgraph.DocumentReader
import atropos.core.specgraph.FoundAtom
import java.nio.file.Path

/** Whether a goal whose steps have all been done is done itself. */
sealed interface SelfHostIntentVerdict {
    /** [evidence] is null for a goal that no document stands behind: its steps are all there is. */
    data class Met(val evidence: String?) : SelfHostIntentVerdict

    /** [closer] is false when the last round of steps did not bring the goal nearer. */
    data class Open(val label: String, val demands: List<FoundAtom>, val closer: Boolean, val evidence: String) : SelfHostIntentVerdict

    /** Everything that can be built is there. What is left contradicts itself or is unclear, and only the owner can settle it. */
    data class ForTheOwner(val questions: List<String>, val evidence: String) : SelfHostIntentVerdict

    /** Nobody could compare the document with what was built. The goal stays open and can be tried again. */
    data class NotChecked(val reason: String) : SelfHostIntentVerdict
}

/**
 * Holds the document a goal came from against what stands in the repository now.
 *
 * Steps that ended only show that work was done, not that it was the work the document asked for.
 * This works for any repository and any document, and for ATROPOS and the documents about ATROPOS
 * in just the same way.
 */
class SelfHostIntentCheck(
    private val repoRoot: Path,
    private val documentPlan: SelfHostDocumentPlan = SelfHostDocumentPlan(repoRoot),
    private val hold: (Map<String, String>, Path) -> CompletionReport = { documents, built ->
        DocumentReader(repoRoot).complete(documents, built)
    }
) {
    fun check(task: String, steps: DagDefinition): SelfHostIntentVerdict {
        val document = try {
            documentPlan.document(task)
        } catch (unreadable: DocumentNotRead) {
            return SelfHostIntentVerdict.NotChecked(unreadable.message.orEmpty())
        }
        if (document == null) {
            return if (SelfHostBootstrapDagFactory.isFromDocument(steps)) {
                SelfHostIntentVerdict.NotChecked("the document these steps came from is no longer there")
            } else SelfHostIntentVerdict.Met(null)
        }
        val report = try {
            hold(mapOf(document.label to document.text), repoRoot)
        } catch (nobody: DocumentNotRead) {
            return SelfHostIntentVerdict.NotChecked(nobody.message.orEmpty())
        }
        val evidence = "intent_check document=${document.label} independent=${report.independent} ${report.summary}"
        return when {
            report.open.isEmpty() && report.questions.isNotEmpty() -> SelfHostIntentVerdict.ForTheOwner(report.questions, evidence)
            report.found.isEmpty() -> SelfHostIntentVerdict.NotChecked("${document.label} asks for nothing that could be checked")
            report.open.isEmpty() -> SelfHostIntentVerdict.Met(evidence)
            else -> SelfHostIntentVerdict.Open(document.label, report.open, closer(steps, report.open), evidence)
        }
    }

    /**
     * More demands were met than were lost again. Otherwise two demands that undo each other would
     * keep a run going for ever. A first round that was cut at the ceiling left demands out, and those do not count as lost.
     */
    private fun closer(steps: DagDefinition, open: List<FoundAtom>): Boolean {
        val asked = steps.nodes.map { it.actionPayload.orEmpty() }
        val met = asked.count { step -> open.none { step.startsWith(it.statement) } }
        val lost = open.count { demand -> asked.none { it.startsWith(demand.statement) } }
        return if (asked.size >= SelfHostDocumentPlan.DEFAULT_MAXIMUM_ATOMS) met > 0 else met > lost
    }
}

package atropos.cli.ui

import atropos.core.AtroposRepoRootLocator
import atropos.core.factory.AppFactoryRouter
import atropos.core.factory.FactoryRunHandoffState
import atropos.core.factory.FactoryRunHistory
import atropos.core.factory.finished
import java.nio.file.Path

class AppFactoryPlanRenderer(
    private val router: AppFactoryRouter = AppFactoryRouter()
) {
    fun renderPlan(prompt: String): String = router.render(router.plan(prompt))
    fun renderRun(prompt: String): String = router.render(router.runLocal(prompt))
    fun renderClarifiedRun(projectId: String, answers: List<Boolean>): String =
        router.render(router.runClarified(projectId, answers))

    /** Wave 1: resume a prior run from its durable lineage. */
    fun renderResume(runId: String): String = router.render(router.resumePlan(runId))
    fun renderStatusList(repoRoot: Path = AtroposRepoRootLocator.resolve()): List<String> = renderStatus(repoRoot).lines()

    /** How the runs of [repoRoot] stand, and what can be done about the last one. */
    fun renderStatus(repoRoot: Path = AtroposRepoRootLocator.resolve()): String {
        val runs = FactoryRunHistory(repoRoot).read()
        return buildString {
            if (runs.known.isEmpty()) appendLine("factory: no runs in this folder yet; /factory run <what to build> starts one")
            else {
                appendLine("factory: ${runs.known.size} runs in this folder, ${runs.known.count { it.finished }} finished")
                val last = runs.known.first()
                appendLine("  last: ${last.runId} ${outcome(last)}")
                appendLine("    steps: ${last.doneAtomIds.size} done, ${last.openWork} open, ${last.failedAtomIds.size} failed, ${last.blockedAtomIds.size} blocked")
                last.stopReason?.let { appendLine("    stopped: $it") }
                if (!last.finished) appendLine("    go on: /factory resume ${last.runId}")
                runs.known.drop(1).take(SHOWN).forEach { appendLine("  before: ${it.runId} ${outcome(it)}") }
            }
            if (runs.unreadable.isNotEmpty()) appendLine("  not readable: ${runs.unreadable.joinToString(", ")}")
        }.trimEnd()
    }

    private fun outcome(run: FactoryRunHandoffState) = if (run.finished) "finished, commit ${run.lastGoodCommit?.take(12)}" else "not finished"

    private companion object {
        const val SHOWN = 4
    }
}

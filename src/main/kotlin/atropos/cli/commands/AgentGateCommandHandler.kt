package atropos.cli.commands

import atropos.cli.ui.AnsiTerminalEngine
import atropos.core.dag.DagExecutionService
import atropos.core.dag.DagNodeState
import atropos.core.AtroposRepoRootLocator
import atropos.core.governance.records.GovernanceRecords
import atropos.core.verification.FalseGreenGuard
import atropos.core.verification.VerifiedCompletionGate
import atropos.core.verification.balance.CompletionClaim

class AgentGateCommandHandler(
    private val ui: AnsiTerminalEngine,
    private val dagService: DagExecutionService,
    private val completionGate: VerifiedCompletionGate,
    private val invalid: (String) -> AgentCommandOutcome.Invalid
) {
    fun execute(args: List<String>): AgentCommandOutcome {
        return when (args.getOrNull(0)?.lowercase()) {
            null, "check" -> check(args)
            "verify" -> {
                val dagId = args.getOrNull(1) ?: return invalid("usage: /agent gate verify <dag-id>")
                val falseCompletions = completionGate.detectFalseCompletions(dagId)
                val text = if (falseCompletions.isEmpty()) "no false completions detected" else "false completions: ${falseCompletions.joinToString(", ")}"
                ui.renderNotice(AgentCommandText.formatBlock("GATE VERIFY", text))
                if (falseCompletions.isEmpty()) AgentCommandOutcome.Completed(text) else AgentCommandOutcome.Invalid(text)
            }
            "complete" -> complete(args)
            "claim" -> claim(args)
            else -> invalid("usage: /agent gate [check|verify|complete|claim]")
        }
    }

    private fun check(args: List<String>): AgentCommandOutcome {
        val nodeId = args.getOrNull(1) ?: return invalid("usage: /agent gate check <node-id>")
        val node = dagService.readNode(nodeId) ?: return invalid("node not found: $nodeId")
        val report = completionGate.evaluateNode(node)
        val text = buildString {
            appendLine("can complete: ${report.canComplete}")
            appendLine("message: ${report.message}")
            report.gateResults.forEach { g ->
                appendLine("  ${if (g.passed) "PASS" else "FAIL"} ${g.gateName}: ${g.detail}")
            }
        }.trimEnd()
        ui.renderNotice(AgentCommandText.formatBlock("GATE CHECK", text))
        return if (report.canComplete) AgentCommandOutcome.Completed(text) else AgentCommandOutcome.Invalid(text)
    }

    private fun complete(args: List<String>): AgentCommandOutcome {
        val nodeId = args.getOrNull(1) ?: return invalid("usage: /agent gate complete <node-id>")
        val node = dagService.readNode(nodeId) ?: return invalid("node not found: $nodeId")
        val flags = flags(args.drop(2))
        val claim = flags["atom"]?.let { atom ->
            CompletionClaim(atom, flags["commit"] ?: "HEAD", list(flags["territory"]).ifEmpty { node.territory },
                list(flags["symbols"]), list(flags["checks"]), node.claimOwner ?: "operator")
        }
        val newState = completionGate.markCompleteAfterVerification(node, claim)
        val text = "node $nodeId state: $newState"
        ui.renderNotice(AgentCommandText.formatBlock("GATE COMPLETE", text))
        return if (newState == DagNodeState.COMPLETE) AgentCommandOutcome.Completed(text) else AgentCommandOutcome.Invalid(text)
    }

    /** `/agent gate claim <atom> <commit> --territory a,b --symbols X,Y --checks c1,c2 [--by who]` (SD12-AF-07). */
    private fun claim(args: List<String>): AgentCommandOutcome {
        val usage = "usage: /agent gate claim <atom-id> <commit> --territory <paths> --symbols <names> --checks <ids> [--by <claimant>]"
        val atom = args.getOrNull(1) ?: return invalid(usage)
        val commit = args.getOrNull(2)?.takeIf { !it.startsWith("--") } ?: return invalid(usage)
        val flags = flags(args.drop(3))
        val claim = CompletionClaim(atom, commit, list(flags["territory"]), list(flags["symbols"]), list(flags["checks"]), flags["by"] ?: "operator")
        val balance = FalseGreenGuard().balance(claim, AtroposRepoRootLocator.resolve())
        GovernanceRecords.sink.emit("completion_claim", mapOf("atom" to atom, "commit" to commit, "claimant" to claim.claimant,
            "balanced" to balance.balanced, "missing" to balance.missing))
        val text = if (balance.balanced) "claim for $atom at $commit balances"
        else "claim for $atom at $commit does not balance:\n" + balance.missing.joinToString("\n") { "  - $it" }
        ui.renderNotice(AgentCommandText.formatBlock("GATE CLAIM", text))
        return if (balance.balanced) AgentCommandOutcome.Completed(text) else AgentCommandOutcome.Invalid(text)
    }

    private fun flags(args: List<String>): Map<String, String> =
        args.windowed(2, 1).filter { it[0].startsWith("--") }.associate { it[0].removePrefix("--") to it[1] }

    private fun list(value: String?): List<String> = value.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
}

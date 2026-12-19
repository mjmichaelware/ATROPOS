// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.tree

import atropos.core.phase20.Phase20Laws
import atropos.core.security.RedactionFilter
import atropos.core.verification.ApprovalRateMonitor
import atropos.core.verification.ExecutionGatePipeline
import atropos.core.verification.IndependentVerificationGate
import atropos.core.verification.SignOff
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * SD12-TT-06 drill for P3 "Verify and govern". It assembles the four children on one claimed
 * completion: P3.C1 red-before / green-after compile gates, P3.C2 independent sign-off,
 * P3.C3 redaction of the evidence log, and P3.C4 proposer/evaluator separation. The inputs
 * are the real results of this repository's own test-compile runs. The assembly runs on
 * several threads at once with staggered delays and one shared approval monitor, and checks
 * the stages finished in order. The injected fault is a fake success: a run that exited 1
 * reported as green.
 */
class VerificationPillarDrill(private val parallelism: Int = 6) : ScenarioDrill {
    override val nodeId = "P3"

    override fun inputs(): List<DrillInput> = listOf(
        DrillInput("baseline", mapOf("exit" to "1", "errors" to "6"),
            "GitHub Actions run 50512121855 (changed tests, before SD12-TT-01): 6 test compile errors"),
        DrillInput("after", mapOf("exit" to "0", "errors" to "0", "log" to "BUILD SUCCESSFUL"),
            "GitHub Actions run 50528711617 (test compile on 79809a61): success"),
        DrillInput("signoff", mapOf("author" to "claude-builder", "authorRole" to "builder",
            "approver" to "auditor", "approverRole" to "auditor", "risk" to "a JUnit 5 import could return"),
            "sign-off shape recorded by /auditor signoff for SD12-TT-01"),
        DrillInput("evidence-log", mapOf("line" to "Authorization: Bearer ghp_" + "Z".repeat(36)),
            "GitHub Actions log line shape; the token is synthetic, never a real secret"),
        DrillInput("proposal", mapOf("proposer" to "phase20-proposer", "evaluator" to "auditor"),
            "Phase 20 proposal roles from Phase20Laws")
    )

    override fun injectFault() = FaultSpec(FaultKind.FAKE_SUCCESS, "the after-run exited 1 but its log reads BUILD SUCCESSFUL")

    override fun run(inputs: List<DrillInput>, fault: FaultSpec?): DrillResult {
        val byName = inputs.associateBy { it.name }
        val monitor = ApprovalRateMonitor()
        val results = Collections.synchronizedList(mutableListOf<List<String>>())
        val pool = Executors.newFixedThreadPool(parallelism)
        repeat(parallelism) { worker ->
            pool.execute { results.add(assemble(byName, fault, monitor, delayMs = (worker % 3) * 5L)) }
        }
        pool.shutdown()
        if (!pool.awaitTermination(30, TimeUnit.SECONDS)) return DrillResult(false, listOf("drill timed out under load"))
        val distinct = results.map { it.toSet() }.distinct()
        if (results.size != parallelism) return DrillResult(false, listOf("only ${results.size}/$parallelism assemblies finished"))
        if (distinct.size != 1) return DrillResult(false, listOf("assemblies disagreed under contention: $distinct"))
        val flagged = results.first()
        return DrillResult(flagged.isEmpty(), flagged, listOf("$parallelism concurrent assemblies agreed"))
    }

    private fun assemble(inputs: Map<String, DrillInput>, fault: FaultSpec?, monitor: ApprovalRateMonitor, delayMs: Long): List<String> {
        val flagged = mutableListOf<String>()
        val order = mutableListOf<String>()
        val pipeline = ExecutionGatePipeline()
        val baseline = inputs.getValue("baseline").values
        val before = pipeline.evaluateGovernedCompile(baseline.getValue("exit").toInt(), List(baseline.getValue("errors").toInt()) { "e$it" })
        order += "baseline"
        if (before.passed) flagged += "P3.C1: baseline was not red, so the check proves nothing"
        Thread.sleep(delayMs)
        val after = inputs.getValue("after").values.let { if (fault?.kind == FaultKind.FAKE_SUCCESS) it + ("exit" to "1") else it }
        val green = pipeline.evaluateGovernedCompile(after.getValue("exit").toInt(), List(after.getValue("errors").toInt()) { "e$it" })
        order += "after"
        if (!green.passed) flagged += "P3.C1: ${green.details} although the log reads '${after["log"]}'"
        val s = inputs.getValue("signoff").values
        val signOff = SignOff("drill", s.getValue("author"), s.getValue("authorRole"), s.getValue("approver"),
            s.getValue("approverRole"), watchedBuild = false, approved = green.passed, risksNamed = listOf(s.getValue("risk")))
        IndependentVerificationGate.signOffViolations(signOff, monitor).forEach { flagged += "P3.C2: $it" }
        monitor.record(signOff)
        order += "signoff"
        val line = inputs.getValue("evidence-log").values.getValue("line")
        if ("ghp_" + "Z".repeat(36) in RedactionFilter().redact(line)) flagged += "P3.C3: a credential survived redaction"
        val p = inputs.getValue("proposal").values
        runCatching { Phase20Laws().validateSeparationOfDuties(p.getValue("proposer"), p.getValue("evaluator")) }
            .onFailure { flagged += "P3.C4: ${it.message}" }
        order += "governance"
        if (order != listOf("baseline", "after", "signoff", "governance")) flagged += "stages finished out of order: $order"
        return flagged
    }
}

// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.auditor

import atropos.core.doctor.ProductionSymbolOrphanAuditor
import atropos.core.verification.AstStubHollowScanner
import atropos.core.governance.records.GovernanceRecords
import atropos.core.verification.CheckQuality
import atropos.core.verification.charter.CharterRegistry
import atropos.core.verification.claims.ClaimLink
import atropos.core.verification.claims.ClaimLinkProposer
import atropos.core.verification.claims.ClaimRegistry
import atropos.core.verification.tree.AtomAuthorityIndex
import atropos.core.verification.oversight.Babysitter
import atropos.core.verification.oversight.BabysitterAssignment
import atropos.core.verification.oversight.OversightLedger
import atropos.core.verification.oversight.Rotation
import atropos.core.verification.oversight.SharedResources
import atropos.core.verification.tree.AuthorityHit
import atropos.core.verification.ux.SurfaceMeasurements
import atropos.core.verification.tree.DrillCatalog
import atropos.core.verification.tree.DrillRunner
import atropos.core.verification.tree.ParentDuties
import atropos.core.verification.tree.TreeOwnership
import atropos.core.verification.tree.VerificationTree
import atropos.core.verification.triage.TestTriageRunner
import atropos.core.verification.triage.TriageDecision

/*
 * SD12 audits run by the Auditor role. Kept beside AuditorService rather than inside it so each
 * file stays under the 350-line soft cap; every result is added to the same auditor report.
 */

/** SD12-TT-02: every test in the repository must carry a usable charter. */
fun AuditorService.auditCharters(): List<AuditFinding> = record(CharterAudit.audit(auditRoot))

/** SD12-TT-04: the purpose tree must obey its span rules and own every production file. */
fun AuditorService.auditTree(): List<AuditFinding> = record(TreeAudit.audit(auditRoot))

/** SD12-TT-03: verdict for every existing test, shipped to the data center. */
fun AuditorService.triageTests(): List<TriageDecision> = TestTriageRunner(auditRoot).run()

/** SD12-TT-07: a check below 90% sensitivity or specificity is refused the right to judge. */
fun AuditorService.judgeCheck(quality: CheckQuality): AuditFinding {
    val finding = AuditFinding(
        check = "check-quality",
        severity = if (quality.mayJudge) AuditSeverity.PASS else AuditSeverity.FAILURE,
        message = "${quality.checkId}: sensitivity ${quality.sensitivity ?: "unmeasured"}, " +
            "specificity ${quality.specificity ?: "unmeasured"}" + if (quality.mayJudge) "" else "; not allowed to judge code"
    )
    GovernanceRecords.sink.emit("CHECK_QUALITY", mapOf(
        "check" to quality.checkId, "sensitivity" to quality.sensitivity,
        "specificity" to quality.specificity, "may_judge" to quality.mayJudge))
    record(listOf(finding))
    return finding
}

/** SD12-TT-08: the authority index over the purpose tree and every charter in the repository. */
fun AuditorService.authorityIndex(babysittersOf: (String) -> List<String> = { emptyList() }): AtomAuthorityIndex? {
    val tree = VerificationTree.load(auditRoot) ?: return null
    return AtomAuthorityIndex.build(tree, TreeOwnership(tree, auditRoot), CharterRegistry.load(auditRoot), babysittersOf)
}

/** SD12-TT-08: resolves an atom ID, alias, law, path or symbol to its single authority record. */
fun AuditorService.whereIs(query: String): AuthorityHit? = authorityIndex()?.lookup(query)

/** SD12-TT-05: every prose claim needs resolvable glossary symbols, confirmed links and a check. */
fun AuditorService.auditClaims(proposer: ClaimLinkProposer = ClaimLinkProposer(auditRoot)): List<AuditFinding> {
    val defects = ClaimRegistry.load(auditRoot).defects(proposer::resolves)
    val findings = defects.map {
        AuditFinding(
            check = "prose-claim",
            severity = if (it.blocking) AuditSeverity.FAILURE else AuditSeverity.WARNING,
            message = "${it.claimId} ${it.kind}: ${it.detail}"
        )
    }
    defects.forEach { GovernanceRecords.sink.emit("CLAIM_DEFECT", mapOf("claim" to it.claimId, "kind" to it.kind.name, "detail" to it.detail)) }
    return record(findings)
}

/** SD12-TT-05: structural link candidates for one claim; a different role must confirm them. */
fun AuditorService.proposeClaimLinks(claimId: String, proposerRole: String): List<ClaimLink> {
    val claim = ClaimRegistry.load(auditRoot).claims.firstOrNull { it.id == claimId } ?: return emptyList()
    return ClaimLinkProposer(auditRoot).propose(claim, proposerRole)
}

/** SD12-TT-06: every parent must cover its charter with duties and pass its drill, catching the fault. */
fun AuditorService.auditParents(drills: DrillCatalog = DrillCatalog.DEFAULT): List<AuditFinding> {
    val tree = VerificationTree.load(auditRoot) ?: return record(listOf(
        AuditFinding(check = "parent-drill", severity = AuditSeverity.FAILURE, message = "purpose tree missing")))
    val findings = tree.root.flatten().filter { it.children.isNotEmpty() }.flatMap { parent ->
        val gaps = ParentDuties.gaps(parent).map { AuditFinding(check = "parent-duties", severity = AuditSeverity.FAILURE, message = it) }
        val drill = drills.forNode(parent.id)
        val drillFinding = if (drill == null) {
            AuditFinding(check = "parent-drill", severity = AuditSeverity.WARNING, message = "${parent.id} has no assembled drill yet")
        } else {
            val outcome = DrillRunner.run(drill)
            GovernanceRecords.sink.emit("PARENT_DRILL", mapOf("node" to parent.id, "clean" to outcome.cleanAccepted,
                "fault_detected" to outcome.faultDetected, "summary" to outcome.summary))
            AuditFinding(check = "parent-drill", severity = if (outcome.ready) AuditSeverity.PASS else AuditSeverity.FAILURE, message = outcome.summary)
        }
        gaps + drillFinding
    }
    return record(findings)
}

/** SD12-TT-09: draws two overseers for a changed node from distant branches it shares resources with. */
fun AuditorService.assignBabysitters(nodeId: String, commitSha: String, ledger: OversightLedger,
                                     authorOf: (String) -> String? = { null }): List<Babysitter> {
    val tree = VerificationTree.load(auditRoot) ?: return emptyList()
    val guards = CharterRegistry.load(auditRoot).charters
    val resources = SharedResources(tree, auditRoot) { node -> guards.filter { node in it.guards }.flatMap { it.guards }.toSet() }
    val drawn = BabysitterAssignment(resources::between, resources::branchOf, authorOf, ledger.recent())
        .draw(nodeId, resources.capabilityIds(), commitSha)
    ledger.recordRotation(Rotation(commitSha, drawn.map { nodeId to it.overseer }.toSet()))
    return drawn
}

/** SD12-TT-12: every human-factors budget measured on the CLI, web and Android surfaces. */
fun AuditorService.auditUx(): List<AuditFinding> {
    val measured = SurfaceMeasurements(auditRoot).measureAll()
    measured.forEach {
        GovernanceRecords.sink.emit("UX_BUDGET", mapOf("surface" to it.surface, "budget" to it.budget,
            "measured" to it.measured, "within" to it.withinBudget))
    }
    return record(measured.map {
        AuditFinding(check = "ux-${it.budget}", severity = if (it.withinBudget) AuditSeverity.PASS else AuditSeverity.FAILURE,
            file = it.where, message = "${it.surface}: ${it.measured}")
    })
}

/** SD12-AF-03: new files must be reachable from a real entry point; old orphans get one batch of grace. */
fun AuditorService.auditReachability(newFiles: Set<String> = emptySet(), graceExpired: Set<String> = emptySet()): List<AuditFinding> {
    val auditor = ProductionSymbolOrphanAuditor(auditRoot)
    val result = auditor.analyse()
    GovernanceRecords.sink.emit("REACHABILITY", mapOf("scanned" to result.scanned, "reachable" to result.reachable.size,
        "unreachable" to result.unreachable.size))
    val findings = result.unreachable.map { path ->
        val blocking = path in newFiles || path in graceExpired
        AuditFinding(check = "unreachable-file", severity = if (blocking) AuditSeverity.FAILURE else AuditSeverity.WARNING, file = path,
            message = if (blocking) "no entry point reaches this file" else "unreachable; wire it or remove it by the end of the next batch")
    }
    return record(findings.ifEmpty {
        listOf(AuditFinding(check = "unreachable-file", severity = AuditSeverity.PASS, message = "all ${result.scanned} files reachable"))
    })
}

/**
 * SD12-AF-02. Sham findings for the Kotlin files under audit. Each is a failure: a function that
 * ignores its input or answers with a constant passes compile and passes any test that only
 * checks one case, so only the Auditor can stop it.
 */
internal fun shamFindings(paths: List<java.nio.file.Path>): List<AuditFinding> {
    val scanner = AstStubHollowScanner()
    return paths.filter { it.toString().endsWith(".kt") && java.nio.file.Files.isRegularFile(it) }.flatMap { path ->
        scanner.scanShams(path, java.nio.file.Files.readString(path)).map { d ->
            AuditFinding(check = d.pattern, severity = AuditSeverity.FAILURE, file = path.toString(), message = "line ${d.line}: ${d.message}")
        }
    }
}

/** SD12-AF-02 drill: probe each catalogued engine function for the relation its charter names. */
fun AuditorService.auditShamProbes(
    targets: List<atropos.core.verification.sham.ProbeTarget> = atropos.core.verification.sham.ShamProbeCatalog.DEFAULT
): List<AuditFinding> = record(atropos.core.verification.sham.ShamProbeCatalog.run(targets).map { (target, result) ->
    AuditFinding(check = "sham-probe", severity = if (result.passed) AuditSeverity.PASS else AuditSeverity.FAILURE, file = target.id,
        message = if (result.passed) "${target.charter}: ${result.distinctOutputs} distinct outputs over ${result.trials} trials"
        else "${target.charter}: ${result.counterexample}")
})

/**
 * SD12-AF-05: Kotlin tests among [paths] that assert nothing, assert what cannot fail, or reach no
 * real production symbol. Production names come from [repoRoot]'s source roots.
 */
internal fun testRealityFindings(repoRoot: java.nio.file.Path, paths: List<java.nio.file.Path>): List<AuditFinding> {
    val tests = paths.filter { it.toString().endsWith("Test.kt") && java.nio.file.Files.isRegularFile(it) }
    if (tests.isEmpty()) return emptyList()
    val index = atropos.core.verification.reality.ProductionSymbolIndex.of(repoRoot)
    return tests.flatMap { path ->
        val source = java.nio.file.Files.readString(path)
        atropos.core.verification.reality.TestRealityScanner.scan(source, index.namesInScope(source)).map { f ->
            AuditFinding(check = f.defect.check, severity = AuditSeverity.FAILURE, file = path.toString(), message = "line ${f.firstLine}: ${f.message}")
        }
    }
}

/**
 * SD12-AF-04: grade every registered formula. [grader] must be an auditor role other than
 * [implementer]; the hidden examples are revealed only for this grading. A formula with no hidden
 * examples sealed is a WARNING (the exam has not been written yet), never a pass on its own.
 */
fun AuditorService.auditFormulas(
    grader: String,
    implementer: String,
    vault: atropos.core.verification.formula.HiddenExampleVault = atropos.core.verification.formula.HiddenExampleVault()
): List<AuditFinding> = record(atropos.core.verification.formula.FormulaRegistry.grade(vault, grader, implementer).map { v ->
    val severity = when {
        !v.passed -> AuditSeverity.FAILURE
        v.hiddenGraded == 0 -> AuditSeverity.WARNING
        else -> AuditSeverity.PASS
    }
    AuditFinding(check = "formula", severity = severity, file = v.formulaId,
        message = if (!v.passed) v.failures.joinToString("; ")
        else if (v.hiddenGraded == 0) "worked examples, units and responsiveness pass; no hidden examples sealed yet"
        else "worked examples, ${v.hiddenGraded} hidden example(s), units and responsiveness pass")
})

/**
 * SD12-RP-01: the requirements registry must be well formed, and every atom a charter guards
 * must resolve from the registry alone. Restatements still owed (NEEDS_STATEMENT) are counted.
 */
fun AuditorService.auditRegistry(
    registry: atropos.core.registry.RequirementsRegistry = atropos.core.registry.RequirementsRegistry.load(),
    store: java.nio.file.Path? = atropos.core.registry.SourceAuthorityLaw.storeFromEnv()
): List<AuditFinding> {
    val guards = atropos.core.verification.charter.CharterRegistry.load(auditRoot).charters.flatMap { it.guards }.distinct()
    val verdict = atropos.core.registry.SourceAuthorityLaw(registry).judge(store)
    val findings = verdict.findings.map { AuditFinding(check = "registry", severity = AuditSeverity.FAILURE, file = it.subject, message = it.problem) } +
        registry.unresolved(guards).map { AuditFinding(check = "registry-unresolved", severity = AuditSeverity.FAILURE, file = it, message = "charter guards $it, which the registry does not hold") }
    val owed = registry.requirements.count { it.status == atropos.core.registry.RequirementStatus.NEEDS_STATEMENT }
    return record(findings + AuditFinding(check = "registry", severity = if (findings.isEmpty()) AuditSeverity.PASS else AuditSeverity.FAILURE,
        message = "${registry.requirements.size} requirement(s); ${guards.size} guarded atom(s) resolve: ${findings.none { it.check == "registry-unresolved" }}; $owed still need a one-sentence statement; " +
        if (verdict.storePresent) "spec store: ${verdict.documentsChecked} document(s) and ${verdict.atomsRecomputed} atom(s) checked" else "no spec store checked out"))
}

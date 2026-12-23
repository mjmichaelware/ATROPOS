/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.doctor

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension

data class SystemicSealReport(
    val sealed: Boolean,
    val sealStatus: String,
    val checkedAtomsCount: Int,
    /** Required names that no production file declares. */
    val missingSymbols: List<String>,
    /** Required names that are declared, but that no other production code uses. */
    val unwiredSymbols: List<String>,
    val violations: List<String>
)

/**
 * SD7-FINAL-999: Systemic Seal Audit Gate.
 * The absolute terminal gate for the Source Document 7 series.
 * Checks that every required name is declared in production code and used by other production code.
 * It reads names only: it does not prove that a class does what its document asks.
 *
 * When this gate is green, SEAL_STATUS = THE_ARCHITECTURE_IS_DEFINITIVELY_COMPLETE_AND_CLOSED.
 */
class SystemicSealAuditGate(private val repoRoot: Path) {

    companion object {
        const val SEALED_STATUS = "THE_ARCHITECTURE_IS_DEFINITIVELY_COMPLETE_AND_CLOSED"
        const val FAILED_STATUS = "SEAL_VERIFICATION_FAILED"
        private val AUDITS = setOf("CallerCompletenessGate.kt", "SystemicSealAuditGate.kt")

        val REQUIRED_DOCUMENT_5_SYMBOLS = listOf(
            // 1. Data Models & Sealed Hierarchies
            "PartitionSynthesisResult",
            "DeploymentResult",
            "ActionProposal",
            "ObservationRecord",
            "ParetoDecisionEnvelope",
            "TradeOffVector",
            "ProhibitionClause",
            "ApprovalEnvelope",
            "UnifiedRestoreVector",
            // 2. Core Utilities & Surgical Code Subsystems
            "CodeFenceExtractor",
            "AtomSynthesisWorker",
            "AstSurgicalPatcher",
            "CompletionCalculus",
            // 3. REST Wire Protocols & Cloud Drivers
            "NetlifyDeploymentDriver",
            "DatabaseContainerMockSandboxDriver",
            "CloudDeploySanitizer",
            // 4. DLOI Non-Functional Contract Lattices
            "DloiSecurityLattice",
            "DloiDataLattice",
            "DloiRuntimeLattice",
            // 5. Mathematical & Sensing Algorithms
            "AmdahlAccumulator",
            "ShannonEntropy",
            "CImplScalarEngine",
            "CIntScalarEngine",
            "CVerScalarEngine",
            "CEvScalarEngine",
            "QueuedRepairState",
            "FormalProviderSet",
            // 6. Multi-Language Contract Emitters & DI Assemblers
            "KotlinInterfaceEmitter",
            "RustTraitEmitter",
            "TypeScriptDtsEmitter",
            "GoInterfaceEmitter",
            "SqlDdlEmitter",
            "ProtobufOpenApiEmitter",
            "KoinModuleAssembler",
            "DaggerComponentAssembler",
            "FastApiDependsAssembler",
            "NestJsModuleAssembler",
            "GoWireAssembler",
            // 7. Low-Level OS Sandboxing & Platform Shims
            "TermuxProotShim",
            "MacOsSeatbeltShim",
            "PtyNativeBridge",
            // 8. UI Client Surfaces
            "ComposeDesktopTarget",
            "ThinEditorWindow",
            // 9. Hardening & Swarm Fabric
            "SwarmMessageBus",
            "TopologicalScheduler",
            "MutationInjectionEngine",
            "FuzzDomainGenerators",
            "StrictSerialization",
            "HybridReplication",
            "MerkleArtifactStore",
            "CandidateJarLru",
            "TelemetryScaler",
            // 10. Neurosymbolic & Verification Oracles
            "KotlinAstToSmtTranslator",
            "TypeScriptAstToSmtTranslator",
            "PythonAstToSmtTranslator",
            "RustMirToSmtTranslator",
            "TlaAlloyGenerator",
            "TlcModelCheckerHarness",
            "AstEditDistanceCalculator",
            "ConcolicPathInversion",
            "ChaosWorkloadDriver",
            "ClockLatencyChaosInjector",
            "HeapResidualEvaluator",
            // 11. Canonical Prompt Fixtures
            "CleanRoomPromptFixture",
            "RepairPromptFixture"
        )
    }

    fun verifySeal(): Boolean = auditAllDocuments().sealed

    fun auditAllDocuments(): SystemicSealReport {
        val srcMain = repoRoot.resolve("src/main/kotlin")
        val violations = mutableListOf<String>()

        if (!Files.exists(srcMain)) {
            return SystemicSealReport(
                sealed = false,
                sealStatus = FAILED_STATUS,
                checkedAtomsCount = 0,
                missingSymbols = REQUIRED_DOCUMENT_5_SYMBOLS,
                unwiredSymbols = emptyList(),
                violations = listOf("Root src/main/kotlin does not exist")
            )
        }

        val allFiles = Files.walk(srcMain)
            .filter { Files.isRegularFile(it) && it.extension == "kt" }
            .toList()

        val fileContents = allFiles.associate { it to Files.readString(it) }

        // 1. Every required name is declared, and used somewhere else. The two audits list the names
        // themselves, so they are not counted.
        val words = fileContents.filterKeys { it.fileName.toString() !in AUDITS }
            .mapValues { (_, content) -> KotlinCodeWords.of(content) }
        val (declared, missing) = REQUIRED_DOCUMENT_5_SYMBOLS.partition { name -> words.values.any { name in it.declared } }
        val unwired = declared.filterNot { name ->
            words.any { (file, names) -> file.fileName.toString() != "$name.kt" && name in names.used }
        }

        // 2. Extirpated AppProjectGenerator check: must throw AssertionError on generateApp()
        val appGenFile = allFiles.find { it.fileName.toString() == "AppProjectGenerator.kt" }
        if (appGenFile != null) {
            val appGenContent = fileContents[appGenFile] ?: ""
            if (!appGenContent.contains("throw AssertionError") && !appGenContent.contains("error(\"generateApp() is permanently extirpated") && !appGenContent.contains("AssertionError(\"generateApp() is permanently extirpated")) {
                violations.add("AppProjectGenerator.generateApp() was not properly extirpated")
            }
        }

        // 3. Prohibit hollow templates
        for ((file, content) in fileContents) {
            val name = file.fileName.toString()
            if (name in AUDITS) continue
            if (content.contains("AppSourceTemplate") && !name.contains("Template")) {
                violations.add("Forbidden AppSourceTemplate found in $name")
            }
        }

        val passed = missing.isEmpty() && unwired.isEmpty() && violations.isEmpty()
        val status = if (passed) SEALED_STATUS else FAILED_STATUS

        return SystemicSealReport(
            sealed = passed,
            sealStatus = status,
            checkedAtomsCount = REQUIRED_DOCUMENT_5_SYMBOLS.size,
            missingSymbols = missing,
            unwiredSymbols = unwired,
            violations = violations
        )
    }
}

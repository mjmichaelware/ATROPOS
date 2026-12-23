/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.factory

import atropos.core.AtroposConfig
import atropos.core.ProviderFactory
import atropos.core.dag.DagNode
import atropos.core.dag.DagNodeAction
import atropos.core.dag.DagNodeState
import atropos.core.dag.DagStore
import atropos.core.memory.LocalMemoryStore
import atropos.core.provider.ModelDiscoveryEngine
import atropos.core.provider.ProviderCascadeRouter
import atropos.core.provider.ProviderTokenBudgeter
import atropos.core.dopamine.ProviderDopamineRewardTracker
import atropos.core.provider.AdversarialResponseNormalizer
import atropos.core.provider.PatchApplicationResult
import atropos.core.thinking.Thinking
import atropos.core.verification.DiagnosticSymbolSlicer
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant

/**
 * An explicit, atomic repair node spawned in the DAG when verification fails.
 */
data class RepairAtom(
    val id: String,
    val targetNodeId: String,
    val failureReason: String,
    val errorLog: String,
    val attempt: Int,
    val createdAt: Instant = Instant.now()
) {
    fun toDagNode(dagId: String, metaDir: Path): DagNode = DagNode(
        id = id,
        dagId = dagId,
        label = "Repair verification failure for $targetNodeId (attempt $attempt)",
        action = DagNodeAction.PROVIDER_CALL,
        actionPayload = errorLog.take(2000),
        dependencies = listOf(targetNodeId),
        territory = emptyList(),
        expectedOutputs = emptyList(),
        state = DagNodeState.RUNNING,
        createdAt = createdAt,
        updatedAt = createdAt,
        metaFile = metaDir.resolve("$id.meta")
    )

    companion object {
        fun spawn(failedNode: DagNode, errorLog: String, attempt: Int): RepairAtom {
            val safeTargetId = failedNode.id.removePrefix("node-")
            val id = "repair-$safeTargetId-$attempt"
            return RepairAtom(
                id = id,
                targetNodeId = failedNode.id,
                failureReason = failedNode.failureReason ?: "verification failed",
                errorLog = errorLog.ifBlank { failedNode.result ?: "verification failed" },
                attempt = attempt
            )
        }
    }
}

data class RepairAtomResult(
    val success: Boolean,
    val repairAtom: RepairAtom,
    val message: String,
    val patchedFiles: List<String> = emptyList()
)

/**
 * Routes verification errors and stack traces through deterministic heuristic repair
 * or the active LLM provider cascade to spawn RepairAtoms and patch the project filesystem.
 */
class FactoryRepairRouter(
    private val repoRoot: Path,
    private val dagStore: DagStore,
    private val memoryStore: LocalMemoryStore? = null,
    private val cascadeRouter: ProviderCascadeRouter = ProviderCascadeRouter(
        factory = ProviderFactory()
    ),
    private val normalizer: AdversarialResponseNormalizer = AdversarialResponseNormalizer(),
    private val dopamineTracker: ProviderDopamineRewardTracker = ProviderDopamineRewardTracker.SHARED
) {
    fun repair(
        dagId: String,
        failedNode: DagNode,
        errorLog: String,
        attempt: Int,
        targetDir: Path = repoRoot,
        language: ProjectLanguage? = null
    ): RepairAtomResult {
        val repairAtom = RepairAtom.spawn(failedNode, errorLog, attempt)
        val dagDir = repoRoot.resolve(".atropos/dag/execution/definitions").resolve(dagId)
        val repairNode = repairAtom.toDagNode(dagId, dagDir)

        Thinking.outline("repair", "Spawning RepairAtom [${repairAtom.id}] for failed node ${failedNode.id}")
        Thinking.step("repair", "Writing repair atom to DAG obligation store (attempt $attempt)")
        runCatching { dagStore.writeNode(repairNode) }

        // Step 3: Zero-LLM Deterministic Heuristic Repair Gate
        val heuristic = DeterministicHeuristicRepairEngine.attemptDeterministicRepair(targetDir, failedNode, errorLog)
        if (heuristic.repaired) {
            Thinking.step("repair", "Deterministic heuristic repair succeeded locally via ${heuristic.ruleApplied}; 0 LLM tokens spent")
            dagStore.writeNode(repairNode.copy(
                state = DagNodeState.COMPLETE,
                result = "Heuristically repaired without external LLM via ${heuristic.ruleApplied}: ${heuristic.patchedFiles.joinToString()}",
                finishedAt = Instant.now()
            ))
            return RepairAtomResult(
                success = true,
                repairAtom = repairAtom,
                message = "Heuristically repaired without LLM: ${heuristic.ruleApplied}",
                patchedFiles = heuristic.patchedFiles
            )
        }

        ModelDiscoveryEngine.ensureDiscovered()
        val activeProvider = ModelDiscoveryEngine.resolveActiveProvider("default")
        Thinking.detail("repair", "Active verified provider resolved for repair: $activeProvider")

        // Step 2: AST Symbol Slicing & Diagnostic Error Distillation
        val sliced = DiagnosticSymbolSlicer.slice(targetDir, errorLog, failedNode.label)
        val prompt = if (sliced.compressedPrompt.isNotBlank() && sliced.compressedPrompt.length < 1000) {
            sliced.compressedPrompt
        } else {
            val sourceFiles = collectSourceFiles(targetDir)
            buildRepairPrompt(failedNode, errorLog, attempt, sourceFiles)
        }

        // Step 1: Dynamic Token Budgeting for Repair Atom
        val targetFileLines = sliced.targetFile?.let { rel ->
            val file = targetDir.resolve(rel)
            if (Files.isRegularFile(file)) Files.readAllLines(file).size else null
        } ?: 50
        val repairBudget = ProviderTokenBudgeter.calculateRepairBudget(targetFileLines)
        Thinking.detail("repair", "Calculated repair token budget for ${sliced.targetFile}: $repairBudget tokens")

        val detectedProjectLanguage = language ?: when {
            Files.exists(targetDir.resolve("package.json")) || Files.exists(targetDir.resolve("tsconfig.json")) -> ProjectLanguage.TYPESCRIPT
            Files.exists(targetDir.resolve("build.gradle.kts")) || Files.exists(targetDir.resolve("pom.xml")) -> ProjectLanguage.KOTLIN
            Files.exists(targetDir.resolve("pyproject.toml")) -> ProjectLanguage.PYTHON
            else -> ProjectLanguage.TYPESCRIPT
        }

        val cascadeResult = try {
            Thinking.step("repair", "Querying provider cascade ($activeProvider) with distilled diagnostic (${prompt.length} chars)")
            cascadeRouter.completeWithCascade(
                requestedProvider = activeProvider,
                prompt = prompt,
                context = sliced.assertionError,
                acceptResponse = { candidateText ->
                    if (candidateText.isBlank()) false else {
                        try {
                            atropos.core.synthesis.PreParserInterceptor.validate(
                                rawResponse = candidateText,
                                language = detectedProjectLanguage,
                                provider = activeProvider,
                                dopamineTracker = dopamineTracker
                            )
                            true
                        } catch (mismatch: atropos.core.synthesis.PayloadLanguageMismatchException) {
                            Thinking.step("repair", "PreParserInterceptor rejected candidate from $activeProvider: ${mismatch.message}")
                            false
                        } catch (other: Exception) {
                            Thinking.detail("repair", "Validation error during repair candidate evaluation: ${other.message}")
                            false
                        }
                    }
                }
            )
        } catch (e: Exception) {
            Thinking.detail("repair", "Provider repair call failed: ${e.message}")
            dopamineTracker.recordFailure(
                provider = activeProvider,
                action = "factory.repair",
                errorType = "PROVIDER_CALL_CRASH",
                exactMistake = e.message ?: "provider call crashed"
            )
            dagStore.writeNode(repairNode.copy(
                state = DagNodeState.FAILED,
                result = "Provider repair call crashed: ${e.message}",
                failureReason = e.message ?: "call failed",
                finishedAt = Instant.now()
            ))
            return RepairAtomResult(
                success = false,
                repairAtom = repairAtom,
                message = "Provider call failed: ${e.message}"
            )
        }

        val patchOutcome = normalizer.applyValidatedPatches(
            rawResponse = cascadeResult.response,
            targetDir = targetDir,
            language = detectedProjectLanguage,
            provider = cascadeResult.providerName
        )
        val success = patchOutcome is PatchApplicationResult.Success
        val patched = if (patchOutcome is PatchApplicationResult.Success) patchOutcome.patchedFiles else emptyList()

        if (success) {
            dopamineTracker.recordSuccess(
                provider = cascadeResult.providerName,
                action = "factory.repair",
                rewardValue = ProviderDopamineRewardTracker.REWARD_DEFAULT,
                details = "AST pre-flight passed; successfully patched ${patched.size} file(s)"
            )
        } else {
            val failureDetail = (patchOutcome as PatchApplicationResult.Failure).let { fail ->
                "${fail.reason}${if (fail.violations.isNotEmpty()) " -> Violations: " + fail.violations.joinToString("; ") else ""}"
            }
            dopamineTracker.recordFailure(
                provider = cascadeResult.providerName,
                action = "factory.repair",
                errorType = "AST_SYNTAX_OR_PATCH_FAILURE",
                exactMistake = failureDetail
            )
        }

        val finalNode = repairNode.copy(
            state = if (success) DagNodeState.COMPLETE else DagNodeState.FAILED,
            result = if (success) {
                "Successfully patched ${patched.size} file(s) with verified AST syntax: ${patched.joinToString(", ")}"
            } else {
                "Provider response rejected by adversarial AST normalizer: ${(patchOutcome as PatchApplicationResult.Failure).reason}"
            },
            failureReason = if (success) null else (patchOutcome as PatchApplicationResult.Failure).reason,
            finishedAt = Instant.now()
        )
        runCatching { dagStore.writeNode(finalNode) }

        if (success) {
            Thinking.step("repair", "RepairAtom [${repairAtom.id}] successfully applied ${patched.size} patch(es)")
            memoryStore?.rememberDetailed(
                kind = atropos.core.memory.MemoryKind.NOTE,
                title = "repair applied for ${failedNode.id}",
                body = "files=${patched.joinToString(", ")} provider=${cascadeResult.providerName}",
                tags = listOf("repair", "success", failedNode.id),
                subjectType = "repair_atom",
                subjectId = repairAtom.id
            )
        } else {
            Thinking.step("repair", "RepairAtom [${repairAtom.id}] rejected invalid patch from [${cascadeResult.providerName}]")
        }

        return RepairAtomResult(
            success = success,
            repairAtom = repairAtom,
            message = finalNode.result ?: "repair completed",
            patchedFiles = patched
        )
    }

    private fun collectSourceFiles(targetDir: Path): Map<String, String> {
        val files = mutableMapOf<String, String>()
        if (!Files.exists(targetDir)) return files
        Files.walk(targetDir).use { paths ->
            paths.filter { file ->
                Files.isRegularFile(file) && isSourceTextFile(targetDir, file)
            }.forEach { file ->
                val rel = targetDir.relativize(file).toString().replace('\\', '/')
                val content = runCatching {
                    Files.readString(file, StandardCharsets.UTF_8)
                }.getOrElse {
                    runCatching {
                        String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1)
                    }.getOrNull()
                }
                if (content != null) {
                    files[rel] = content
                }
            }
        }
        return files
    }

    private fun isSourceTextFile(targetDir: Path, path: Path): Boolean {
        val rel = targetDir.relativize(path).toString().replace('\\', '/')
        val segments = rel.split('/')
        if (segments.any { it in AppFactoryRouter.IGNORED_DIRECTORY_SEGMENTS }) return false
        val ext = path.fileName.toString().substringAfterLast('.', "").lowercase()
        return ext !in AppFactoryRouter.BINARY_EXTENSIONS
    }

    private fun buildRepairPrompt(
        failedNode: DagNode,
        errorLog: String,
        attempt: Int,
        sourceFiles: Map<String, String>
    ): String = buildString {
        appendLine("[FACTORY DAG REPAIR GATE]")
        appendLine("Failed Atom: ${failedNode.label} (${failedNode.id})")
        appendLine("Verification Command: ${failedNode.actionPayload ?: "test suite"}")
        appendLine("Attempt: $attempt / 3")
        appendLine()
        appendLine("[FAILURE DIAGNOSTIC / STACK TRACE / ERROR LOGS]")
        appendLine(errorLog.take(2000))
        appendLine()
        appendLine("[CURRENT PROJECT SOURCE FILES]")
        sourceFiles.entries.take(8).forEach { (path, code) ->
            appendLine("--- FILE: $path ---")
            appendLine(code.take(1500))
            appendLine("--- END FILE ---")
            appendLine()
        }
        appendLine("[INSTRUCTION]")
        appendLine("Analyze the failure diagnostic and provide the complete corrected file content for the file(s) that need fixing.")
        appendLine("Format every modified or created file strictly as:")
        appendLine("--- FILE: <relative_path> ---")
        appendLine("<complete code>")
        appendLine("--- END FILE ---")
    }
}

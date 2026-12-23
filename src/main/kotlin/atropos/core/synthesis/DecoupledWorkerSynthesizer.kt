/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.synthesis

import atropos.core.agent.CleanRoomPromptContract
import atropos.core.contract.ContractLattice
import atropos.core.planning.PartitionCluster
import atropos.core.provider.ProviderCascadeRouter
import atropos.core.toolchain.NativeToolchainRegistry
import atropos.core.toolchain.ToolchainDiagnostic
import atropos.core.verification.DiagnosticSeverity
import atropos.core.worktree.IsolatedWorktreeService
import java.nio.file.Files
import java.nio.file.Path

data class WorkerSynthesisResult(
    val clusterId: String,
    val success: Boolean,
    val worktreePath: Path,
    val diagnostics: List<ToolchainDiagnostic>
)

class DecoupledWorkerSynthesizer(
    private val worktreeService: IsolatedWorktreeService,
    private val cascadeRouter: ProviderCascadeRouter,
    private val toolchains: NativeToolchainRegistry = NativeToolchainRegistry
) {
    private val repairLoop: CompilerDiagnosticRepairLoop = CompilerDiagnosticRepairLoop(cascadeRouter)

    fun synthesizeCluster(
        cluster: PartitionCluster,
        lattice: ContractLattice,
        h0: String
    ): WorkerSynthesisResult {
        val wtResult = runCatching {
            worktreeService.createWorktree(cluster.clusterId, cluster.assignedTerritory.toList())
        }.getOrNull()

        val worktreePath = wtResult?.record?.worktreePath
            ?: Files.createTempDirectory("worktree-${cluster.clusterId}")

        for ((relPath, content) in lattice.interfaceFiles) {
            val target = worktreePath.resolve(relPath)
            Files.createDirectories(target.parent)
            Files.writeString(target, content)
        }

        // SD7-R-050: State-transition operator σ_{t+1}=δ(σ_t,a_{r,t},I) for isolated agents folding successive atoms
        var sigma = h0
        for (node in cluster.nodes) {
            sigma = foldMemoryState(sigma, node.id, lattice.latticeId)
            val prompt = CleanRoomPromptContract.buildPrompt(node, lattice, sigma)
            val cascadeResult = cascadeRouter.completeWithCascade(
                requestedProvider = "default",
                prompt = prompt,
                context = ""
            )

            var responseCode = cascadeResult.response.trim()
            if (responseCode.startsWith("```")) {
                responseCode = responseCode.substringAfter("\n").substringBeforeLast("```").trim()
            }

            val targetFile = node.territory.firstOrNull() ?: "src/main/kotlin/atropos/generated/${node.id}.kt"
            val targetPath = worktreePath.resolve(targetFile)
            Files.createDirectories(targetPath.parent)
            Files.writeString(targetPath, responseCode)
        }

        val driver = toolchains.getDriver("kotlin") ?: toolchains.requireDriver("kotlin")
        var compileResult = driver.compile(worktreePath)

        if (!compileResult.passed || compileResult.exitCode != 0) {
            val basePrompt = "Cluster ${cluster.clusterId} root H0=$h0"
            val repairResult = repairLoop.repair(worktreePath, driver, compileResult, basePrompt)
            compileResult = repairResult
        }

        // Neurosymbolic verification suite
        atropos.core.neurosymbolic.ActorTerritoryMessageChecker().verifyNoSharedMemory(worktreePath)
        atropos.core.neurosymbolic.HoareLogicAnnotationScanner().checkCoverage(worktreePath)
        val proof = atropos.core.neurosymbolic.SmtEquivalenceProver().dischargeContracts(worktreePath)
        val refutation = proof.counterExample?.let { obligation ->
            ToolchainDiagnostic(obligation, 0, 0, "SMT_CONTRACT_REFUTED", proof.detail, DiagnosticSeverity.ERROR)
        }
        atropos.core.neurosymbolic.TriModelDisputationArbitrator().arbitrate(listOf(h0))

        return WorkerSynthesisResult(
            clusterId = cluster.clusterId,
            success = compileResult.passed && compileResult.exitCode == 0 && refutation == null,
            worktreePath = worktreePath,
            diagnostics = compileResult.diagnostics + listOfNotNull(refutation)
        )
    }

    private fun foldMemoryState(sigmaT: String, atomId: String, interfaceId: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        digest.update("$sigmaT:$atomId:$interfaceId".toByteArray(Charsets.UTF_8))
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

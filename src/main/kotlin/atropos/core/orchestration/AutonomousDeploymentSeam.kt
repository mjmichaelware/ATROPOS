/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.orchestration

import atropos.core.certificate.CertificateEvidence
import atropos.core.certificate.ZeroEntropyAttestationVerifier
import atropos.core.factory.AutonomousDeliveryEngine
import atropos.core.factory.Deployment
import atropos.core.factory.DeploymentEnvironment
import atropos.core.factory.DeploymentService
import atropos.core.factory.TargetPlatform
import atropos.core.memory.LocalMemoryStore
import atropos.core.ops.CloudDeploySanitizer
import atropos.core.ops.DeployableFiles
import atropos.core.ops.NetlifyDeploymentDriver
import atropos.core.ops.VercelDeploymentDriver
import atropos.core.policy.ActionActor
import atropos.core.policy.ActionProposal
import atropos.core.policy.AgencyDisposition
import atropos.core.policy.BoundedAgencyGate
import atropos.core.policy.PolicyActionClass
import atropos.core.policy.TypedProposalSchema
import java.nio.file.Path

/**
 * SD7-T4-010: Uniform non-mock delivery seam abstracting hosting behind a single contract.
 */
interface CloudDeploymentAdapter {
    /** The files [deploy] will publish, by their public path. They are checked for secrets first. */
    fun filesToPublish(targetDir: Path): Map<String, Path> = DeployableFiles.built(targetDir)

    fun deploy(targetDir: Path, domain: String): CloudDeploymentResult
}

data class CloudDeploymentResult(
    val success: Boolean,
    val productionUrl: String?,
    val httpStatusCode: Int?,
    val diagnostic: String? = null
)

data class OrchestrationReport(
    val success: Boolean,
    val artifactPath: Path?,
    val h0: String,
    val hDoc: String,
    val stageReached: String,
    val failureReason: String?
)

/**
 * Autonomous deployment and cloud delivery seam for [AutonomousWaveOrchestrator].
 */
class AutonomousDeploymentSeam(
    private val agencyGate: BoundedAgencyGate,
    private val memoryStore: LocalMemoryStore
) {
    /**
     * SD7-T4-010: Uniform non-mock cloud deployment delivery seam.
     * Cap(P_theta) ∩ Cap(A_write) = ∅: cannot self-authorize deploy writes; routes through BoundedAgencyGate.
     * Requires HTTP 200 health-check verification post-deployment.
     * Mock deploys returning unverified or fake URLs fail closed.
     */
    fun deployCloud(
        adapter: CloudDeploymentAdapter,
        targetDir: Path,
        domain: String
    ): CloudDeploymentResult {
        val agencyAdmission = agencyGate.evaluate(
            ActionProposal(
                actionClass = PolicyActionClass.NETWORK,
                actor = ActionActor.SystemService("AutonomousWaveOrchestrator"),
                networkTarget = domain,
                schema = TypedProposalSchema.NetworkRequestProposal(targetUrl = domain, method = "POST")
            )
        )
        if (agencyAdmission.disposition != AgencyDisposition.ALLOWED) {
            return CloudDeploymentResult(
                success = false,
                productionUrl = null,
                httpStatusCode = null,
                diagnostic = "deployment rejected by BoundedAgencyGate: ${agencyAdmission.reason}"
            )
        }

        CloudDeploySanitizer.leakIn(adapter.filesToPublish(targetDir))?.let { leak ->
            return CloudDeploymentResult(false, null, null, "deployment rejected: $leak")
        }

        val result = adapter.deploy(targetDir, domain)
        if (!result.success || result.httpStatusCode != 200 || result.productionUrl.isNullOrBlank()) {
            memoryStore.rememberFailure(
                subjectType = "cloud_deployment",
                subjectId = domain,
                title = "Cloud deployment health check failed",
                body = "domain=$domain status=${result.httpStatusCode} diagnostic=${result.diagnostic}",
                tags = listOf("deployment", "cloud", "failure")
            )
            return CloudDeploymentResult(
                success = false,
                productionUrl = result.productionUrl,
                httpStatusCode = result.httpStatusCode,
                diagnostic = "deployment rejected: ${result.diagnostic ?: "no answer from the service"}"
            )
        }
        return result
    }

    /**
     * SD7-T4-014 / SD7-R-030 / SD7-R-031 / SD7-R-067:
     * Autonomous delivery asserting live health checks and deterministic platform assembly.
     */
    fun deliverAutonomous(
        platform: TargetPlatform,
        env: DeploymentEnvironment,
        domain: String,
        gitCommitHash: String,
        worktreePath: Path
    ): Deployment {
        // Prove first: nothing ships while a claim of the certificate has no evidence.
        val release = ZeroEntropyAttestationVerifier()
            .verify(worktreePath, CertificateEvidence.inDirectory(worktreePath.resolve(CertificateEvidence.DIRECTORY)))
        val proved = release.certificate.rootCommitHash
        check(proved == gitCommitHash) { "not delivered: the proofs are for $proved, not for $gitCommitHash" }
        val deliveryEngine = AutonomousDeliveryEngine()
        val deployment = deliveryEngine.deliver(env, domain, gitCommitHash, platform) { ship(platform, domain, worktreePath) }
        deliveryEngine.emitZeroEntropyProof(deployment, release, worktreePath.resolve(".atropos/proofs"))
        return deployment
    }

    private fun ship(platform: TargetPlatform, domain: String, worktreePath: Path) {
        when (platform) {
            TargetPlatform.CONTAINER -> {
                DeploymentService().produceOciImage(worktreePath, domain)
            }
            TargetPlatform.LOCAL_DIST, TargetPlatform.ANDROID_APK, TargetPlatform.JVM_JAR, TargetPlatform.NATIVE_ELF -> {
                DeploymentService().packageLocalDist(worktreePath, domain, platform)
            }
            TargetPlatform.VERCEL -> {
                val driver = VercelDeploymentDriver()
                requireLive(deployCloud(driver, worktreePath, domain))
            }
            TargetPlatform.NETLIFY -> {
                val driver = NetlifyDeploymentDriver()
                // Netlify serves the files as they are, so only what the build produced may go there.
                requireLive(deployCloud(driver, worktreePath.resolve("dist"), domain))
            }
            // Changing a live database cannot be undone, and no owner rule allows it unattended yet.
            TargetPlatform.SUPABASE -> error("not delivered: ATROPOS does not apply database migrations on its own")
        }
    }

    /** A cloud deployment that did not answer is not delivered, so it earns no certificate. */
    private fun requireLive(result: CloudDeploymentResult) {
        check(result.success) { "not delivered: ${result.diagnostic}" }
    }

    /**
     * SD7-T-101: Fail-closed credential check for cloud platforms.
     * Aborts with terminal error code 78 if platform token is missing. Never returns Success with deploymentUrl = null.
     */
    fun validateTokens() {
        val vercel = System.getenv("VERCEL_TOKEN")
        val netlify = System.getenv("NETLIFY_TOKEN")
        if (vercel.isNullOrBlank() && netlify.isNullOrBlank()) {
            throw IllegalStateException("Terminal rejection (exit code 78): Required platform token is null or empty. Fail-closed enforced.")
        }
    }

    fun verifyVercelWireContract(driver: VercelDeploymentDriver, sampleBytes: ByteArray): Map<String, String> {
        return driver.uploadFileContract(sampleBytes)
    }

    fun wireOrphanSubsystems(repoRoot: Path, orchestrator: AutonomousWaveOrchestrator): WiredSubsystems {
        return SystemicOrphanDoctor(repoRoot).wireAll(orchestrator)
    }
}

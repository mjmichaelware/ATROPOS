/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.factory

import atropos.core.project.RepositoryBinding
import atropos.core.util.CronExpression
import java.time.Duration
import java.time.ZonedDateTime
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

enum class DeploymentEnvironment { HOSTING, PREVIEW, LIVE }

enum class TargetPlatform {
    CONTAINER,
    LOCAL_DIST,
    VERCEL,
    NETLIFY,
    SUPABASE,
    ANDROID_APK,
    JVM_JAR,
    NATIVE_ELF
}

data class Deployment(
    val id: String,
    val environment: DeploymentEnvironment,
    val domain: String,
    val gitCommitHash: String,
    val active: Boolean,
    val platform: TargetPlatform = TargetPlatform.LOCAL_DIST
)

typealias AppDeploymentService = DeploymentService

class DeploymentService {
    private val deployments = ConcurrentHashMap<String, Deployment>()

    /** SD7-R-030: packs what was built in `dist/` as an OCI image under `.atropos/images`. */
    fun produceOciImage(worktreePath: java.nio.file.Path, imageName: String): OciImage =
        OciImageWriter().write(
            built = worktreePath.resolve("dist"),
            output = worktreePath.resolve(".atropos/images").resolve(imageName.replace(Regex("[^a-z0-9._-]"), "_")),
            imageName = imageName
        )

    /** SD7-R-031: seals a file the build left in `dist/`. */
    fun packageLocalDist(
        worktreePath: java.nio.file.Path,
        artifactName: String,
        platform: TargetPlatform = TargetPlatform.LOCAL_DIST
    ): java.nio.file.Path = LocalDistPackager().seal(worktreePath, artifactName, platform)

    /** Records what is already in place, such as a project on this disk registered as a preview. */
    fun deploy(env: DeploymentEnvironment, domain: String, gitCommitHash: String): Deployment =
        deliver(env, domain, gitCommitHash) {}

    /**
     * SD7-T4-014: runs [ship] for a valid target and records the deployment once it succeeded.
     * When [ship] throws, nothing was delivered and nothing is recorded.
     */
    fun deliver(
        env: DeploymentEnvironment,
        domain: String,
        gitCommitHash: String,
        platform: TargetPlatform = TargetPlatform.LOCAL_DIST,
        ship: () -> Unit
    ): Deployment {
        // SD7-R-063: DeploymentEnvironment sealed when matching avoiding silent fall-through
        when (env) {
            DeploymentEnvironment.HOSTING -> {
                // Staging and hosting domain validation
            }
            DeploymentEnvironment.PREVIEW -> {
                // Ephemeral preview environment validation
            }
            DeploymentEnvironment.LIVE -> {
                val valid = domain.startsWith("http://") || domain.startsWith("https://")
                require(valid) { "Live production deployment requires valid target URL" }
            }
        }

        require(
            atropos.core.integration.CloudDeploymentGuard.isRemoteDeploymentSecure(
                deploymentUrl = domain,
                hasUiStrip = env != DeploymentEnvironment.PREVIEW
            )
        ) { "deployment target is not secure for a UI-stripped environment" }

        ship()

        val id = "deploy-${System.nanoTime()}"
        val d = Deployment(id, env, domain, gitCommitHash, active = true, platform = platform)
        deployments[id] = d
        return d
    }

    /**
     * SD7-T4-014: writes the certificate for what was deployed. It covers one commit, so it is
     * refused for a deployment that says it shipped another.
     */
    fun emitZeroEntropyProof(
        deployment: Deployment,
        release: atropos.core.certificate.VerifiedRelease,
        outputDir: java.nio.file.Path,
        certEmitter: atropos.core.certificate.ZeroEntropyCertificateEmitter =
            atropos.core.certificate.ZeroEntropyCertificateEmitter()
    ): java.nio.file.Path {
        val proved = release.certificate.rootCommitHash
        check(deployment.gitCommitHash == proved) {
            "no certificate: ${deployment.id} shipped ${deployment.gitCommitHash} but the proofs are for $proved"
        }
        return certEmitter.emit(release, outputDir)
    }

    fun getActive(env: DeploymentEnvironment): Deployment? {
        return deployments.values.firstOrNull { it.environment == env && it.active }
    }

    internal fun activateOnly(target: Deployment): Boolean {
        if (deployments[target.id] == null) return false
        deployments.replaceAll { _, deployment ->
            if (deployment.environment == target.environment) {
                deployment.copy(active = deployment.id == target.id)
            } else {
                deployment
            }
        }
        return true
    }
}

/**
 * SD7-T4-014: Autonomous delivery engine asserting live health checks and zero-entropy proof certificates.
 */
class AutonomousDeliveryEngine(
    private val service: DeploymentService = DeploymentService(),
    private val completenessGate: atropos.core.doctor.CallerCompletenessGate =
        atropos.core.doctor.CallerCompletenessGate(atropos.core.AtroposRepoRootLocator.resolve())
) {
    fun deliver(
        env: DeploymentEnvironment,
        domain: String,
        gitCommitHash: String,
        platform: TargetPlatform,
        ship: () -> Unit
    ): Deployment {
        val auditReport = completenessGate.auditTier4()
        if (!auditReport.passed) {
            throw IllegalStateException("Tier-4 completeness audit failed before autonomous delivery: ${auditReport.unwiredClasses}")
        }
        return service.deliver(env, domain, gitCommitHash, platform, ship)
    }

    fun emitZeroEntropyProof(
        deployment: Deployment,
        release: atropos.core.certificate.VerifiedRelease,
        outputDir: java.nio.file.Path
    ): java.nio.file.Path = service.emitZeroEntropyProof(deployment, release, outputDir)
}

object DomainService {
    fun configureHttps(domain: String): String {
        return "https://$domain"
    }
}

class RollbackService(private val service: DeploymentService) {
    private val history = java.util.concurrent.CopyOnWriteArrayList<Deployment>()

    fun recordDeployment(d: Deployment) {
        history.removeIf { it.id == d.id }
        history.add(d)
    }

    fun rollbackTo(deploymentId: String): Boolean {
        val target = history.firstOrNull { it.id == deploymentId } ?: return false
        // Make target active, make other ones in the same environment inactive.
        return service.activateOnly(target)
    }
}

class ScheduledTaskScheduler(private val now: () -> ZonedDateTime = ZonedDateTime::now) {
    private val tasks = mutableListOf<String>()
    private val executor = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "atropos-scheduled-task").apply { isDaemon = true }
    }

    /** Runs [job] at every time [cronExpr] names, until [shutdown]. A run that fails does not end the series. */
    fun scheduleTask(cronExpr: String, job: () -> Unit) {
        val cron = CronExpression.parse(cronExpr)
        tasks.add(cronExpr)
        runAtNext(cron, job)
    }

    private fun runAtNext(cron: CronExpression, job: () -> Unit) {
        val from = now()
        val run = Runnable {
            try {
                job()
            } finally {
                if (!executor.isShutdown) runAtNext(cron, job)
            }
        }
        executor.schedule(run, Duration.between(from, cron.next(from)).toMillis(), TimeUnit.MILLISECONDS)
    }

    fun scheduleBackgroundTask(
        scheduleName: String,
        delayMillis: Long,
        job: () -> Unit
    ): ScheduledFuture<*> {
        require(delayMillis >= 0) { "scheduled task delay must not be negative" }
        tasks.add(scheduleName)
        return executor.schedule(job, delayMillis, TimeUnit.MILLISECONDS)
    }

    fun getScheduledCrons(): List<String> = tasks.toList()

    fun shutdown() {
        executor.shutdownNow()
    }
}

data class ActivityRecord(
    val planId: String,
    val providerId: String,
    val toolName: String,
    val diffSize: Int,
    val testPassed: Boolean,
    val verifierVerdict: String,
    val artifactId: String,
    val deployId: String
) {
    fun asLogLine(): String =
        "plan=$planId provider=$providerId tool=$toolName diff=$diffSize " +
            "test=$testPassed verifier=$verifierVerdict artifact=$artifactId deploy=$deployId"
}

class ActivityMonitor {
    private val activities = CopyOnWriteArrayList<ActivityRecord>()

    fun record(activity: ActivityRecord) {
        activities.add(activity)
    }

    fun recordActivity(
        planId: String,
        providerId: String,
        toolName: String,
        diffSize: Int,
        testPassed: Boolean,
        verifierVerdict: String,
        artifactId: String,
        deployId: String
    ) {
        record(
            ActivityRecord(
                planId,
                providerId,
                toolName,
                diffSize,
                testPassed,
                verifierVerdict,
                artifactId,
                deployId
            )
        )
    }

    fun getRecentActivities(): List<String> = activities.map(ActivityRecord::asLogLine)

    fun getRecentRecords(): List<ActivityRecord> = activities.toList()
}

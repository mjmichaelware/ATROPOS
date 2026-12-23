package atropos.core.policy

import atropos.core.AtroposRepoRootLocator
import atropos.core.AtroposConfig
import atropos.core.integration.IntegrationRegistry
import atropos.core.paid.EmergencyPaidGate
import atropos.core.security.RedactionFilter
import atropos.core.security.SecretSinkKind
import atropos.core.security.SecretSinkMatrix
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.util.UUID

enum class PolicyActionClass {
    SHELL,
    GIT,
    FILE_MUTATION,
    PATCH_APPLY,
    BUILD_TEST,
    PROVIDER_CALL,
    NETWORK,
    DAEMON,
    QUEUE,
    SMOKE
}

enum class PolicyDecisionType {
    ALLOW,
    DENY,
    APPROVAL_REQUIRED
}

data class ExecutionPolicyRequest(
    val actionClass: PolicyActionClass,
    val command: List<String> = emptyList(),
    val cwd: Path? = null,
    val targetPaths: List<String> = emptyList(),
    val providerId: String? = null,
    val networkTarget: String? = null,
    val paidProvider: Boolean = false,
    val metadata: Map<String, String> = emptyMap(),
    /** Who asks. Null when the caller did not say, which never counts as the owner. */
    val actor: ActionActor? = null
)

data class ExecutionPolicyDecision(
    val id: String,
    val decision: PolicyDecisionType,
    val actionClass: PolicyActionClass,
    val destructive: Boolean,
    val reason: String,
    val timeoutMillis: Long? = null,
    val maxOutputBytes: Int? = null
) {
    val allowed: Boolean get() = decision == PolicyDecisionType.ALLOW
}

data class ExecutionPolicyAuditRecord(
    val decidedAt: Instant,
    val request: ExecutionPolicyRequest,
    val decision: ExecutionPolicyDecision,
    /** How many callers the side-effect inventory was enforcing when this was decided. */
    val sideEffectInventorySize: Int = 0
) {
    fun encode(redactionFilter: RedactionFilter): String = buildString {
        append("ts=").append(decidedAt)
        append("\taction=").append(request.actionClass.name)
        append("\tdecision=").append(decision.decision.name)
        append("\tdestructive=").append(decision.destructive)
        append("\treason=").append(redactionFilter.redact(decision.reason).replace('\t', ' '))
        append("\tside_effect_inventory=").append(sideEffectInventorySize)
        append("\tprovider=").append(request.providerId.orEmpty())
        append("\tnetwork=").append(redactionFilter.redact(request.networkTarget.orEmpty()).replace('\t', ' '))
        append("\tcommand=").append(redactionFilter.redact(request.command.joinToString(" ")).replace('\t', ' '))
        append("\tpaths=").append(redactionFilter.redact(request.targetPaths.joinToString(",")).replace('\t', ' '))
        append("\tmeta=").append(
            redactionFilter.redact(
                request.metadata.entries.joinToString(",") { (key, value) ->
                    "${key.trim()}=${value.replace(',', ' ')}"
                }
            )
        )
    }
}

class ExecutionPolicyAuditStore(
    private val repoRoot: Path = AtroposRepoRootLocator.resolve(),
    private val redactionFilter: RedactionFilter = RedactionFilter()
) {
    private val policyRoot = repoRoot.resolve(".atropos/policy").normalize()
    private val auditLog = policyRoot.resolve("audit.log").normalize()

    fun append(record: ExecutionPolicyAuditRecord) {
        Files.createDirectories(policyRoot)
        val line = record.encode(redactionFilter) + "\n"
        val current = if (Files.isRegularFile(auditLog)) Files.readString(auditLog, StandardCharsets.UTF_8) else ""
        val tmp = policyRoot.resolve("audit.${System.nanoTime()}.tmp")
        Files.writeString(tmp, current + line, StandardCharsets.UTF_8)
        try {
            Files.move(tmp, auditLog, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: Exception) {
            Files.move(tmp, auditLog, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    fun latest(limit: Int = 50): List<String> {
        if (!Files.isRegularFile(auditLog)) return emptyList()
        return Files.readAllLines(auditLog, StandardCharsets.UTF_8).takeLast(limit.coerceIn(1, 500))
    }
}

/**
 * The single policy authority. There is exactly one of these in the tree and
 * there must never be a second.
 *
 * `evaluate` is `open` purely so tests can drive a caller through a chosen
 * disposition — `APPROVAL_REQUIRED` is unreachable for the SHELL and GIT action
 * classes, so without this seam the approval branch of a shell caller could not
 * be exercised. Overriding it in production code would be a second policy
 * engine and is prohibited.
 */
open class ExecutionPolicyEngine(
    private val repoRoot: Path = AtroposRepoRootLocator.resolve(),
    private val auditStore: ExecutionPolicyAuditStore = ExecutionPolicyAuditStore(repoRoot),
    private val redactionFilter: RedactionFilter = RedactionFilter(),
    private val localOnly: Boolean = AtroposConfig.load().runtime.localOnly,
    private val paidGate: EmergencyPaidGate = EmergencyPaidGate(),
    private val agentMode: () -> String = AgentMode::current,
    private val networkOn: () -> Boolean = { SecretSinkMatrix.isEgressPermitted(SecretSinkKind.EGRESS_URL) }
) {
    open fun evaluate(request: ExecutionPolicyRequest): ExecutionPolicyDecision {
        val decision = decide(request)
        // The inventory size travels in its own audit column, not appended to
        // the reason. The reason is the refusal — callers match on it and show
        // it to the operator — and a diagnostic counter glued onto the end
        // makes "forbidden target path" stop being that string.
        auditStore.append(
            ExecutionPolicyAuditRecord(
                Instant.now(),
                request,
                decision,
                sideEffectInventorySize = SideEffectInventory.getEnforcedCallers().size
            )
        )
        return decision
    }

    private fun decide(request: ExecutionPolicyRequest): ExecutionPolicyDecision {
        val destructive = request.actionClass in setOf(
            PolicyActionClass.FILE_MUTATION,
            PolicyActionClass.PATCH_APPLY,
            PolicyActionClass.DAEMON
        ) || request.command.any { it.lowercase() in destructiveTokens }

        fun allow(reason: String, timeoutMillis: Long? = null, maxOutputBytes: Int? = null) =
            ExecutionPolicyDecision(nextId(), PolicyDecisionType.ALLOW, request.actionClass, destructive, reason, timeoutMillis, maxOutputBytes)
        fun deny(reason: String) =
            ExecutionPolicyDecision(nextId(), PolicyDecisionType.DENY, request.actionClass, destructive, reason)
        fun approve(reason: String) =
            ExecutionPolicyDecision(nextId(), PolicyDecisionType.APPROVAL_REQUIRED, request.actionClass, destructive, reason)

        val rawCommand = request.command.joinToString(" ").trim()
        val loweredCommand = rawCommand.lowercase()

        if (request.command.any { it.contains('\n') || it.contains('\r') }) {
            return deny("multiline commands are not allowed")
        }

        AgentMode.refusal(agentMode(), request)?.let { return deny(it) }

        val isFactory = request.metadata["mode"] == "factory" || request.metadata["factory_mode"] == "true"
        val globalCeiling = GlobalByteCeilingPolicy.resolveByteCeiling(isFactory)

        if (isPermittedCompilerBinary(request.command)) {
            return allow("whitelisted toolchain compiler execution permitted", maxOutputBytes = globalCeiling)
        }

        if (request.targetPaths.any(::forbiddenPath)) {
            return deny("forbidden target path")
        }

        when (request.actionClass) {
            PolicyActionClass.SHELL,
            PolicyActionClass.SMOKE -> {
                if (containsNestedShellInvocation(request.command)) {
                    return deny("nested shell invocation refused")
                }
                if (loweredCommand.contains("rm -rf /") || loweredCommand.contains("mkfs") || loweredCommand.contains("shutdown")) {
                    return deny("destructive shell command refused")
                }
                if (shellControlOperators.any { loweredCommand.contains(it) }) {
                    return deny("shell chaining or redirects refused")
                }
                if (networkTokens.any { loweredCommand.contains(it) }) {
                    return deny("network shell command refused")
                }
                return allow("bounded local shell command allowed", timeoutMillis = 120_000L, maxOutputBytes = 64 * 1024)
            }

            PolicyActionClass.GIT -> {
                val subcommand = request.command.getOrNull(1)?.lowercase().orEmpty()
                if (subcommand in setOf("commit", "push", "reset", "clean", "checkout", "fetch", "pull")) {
                    return deny("git mutation or remote command refused")
                }
                return allow("read-only git command allowed", timeoutMillis = 30_000L, maxOutputBytes = 128 * 1024)
            }

            PolicyActionClass.FILE_MUTATION,
            PolicyActionClass.PATCH_APPLY -> {
                if (request.targetPaths.isEmpty()) return deny("mutation requires explicit target paths")
                return allow("repository-scoped mutation allowed", timeoutMillis = 60_000L, maxOutputBytes = 128 * 1024)
            }

            PolicyActionClass.BUILD_TEST -> {
                val first = request.command.firstOrNull().orEmpty()
                if (first !in setOf("./gradlew", "gradlew", "java", "javac", "kotlinc", "pytest", "python", "python3", "npm", "node", "cargo", "go", "mvn", "sh")) {
                    return deny("build/test command refused")
                }
                return allow("bounded build/test command allowed", timeoutMillis = 900_000L, maxOutputBytes = 256 * 1024)
            }

            PolicyActionClass.PROVIDER_CALL -> {
                if (localOnly && request.metadata["provider_local"] != "true") {
                    return deny("local-only mode blocks remote provider calls")
                }
                if (request.paidProvider) {
                    val provider = request.providerId
                    if (provider.isNullOrBlank() || !paidGate.isProviderUnlocked(provider)) {
                        return deny("paid provider remains locked")
                    }
                }
                if (request.providerId.isNullOrBlank()) {
                    return deny("provider call requires provider id")
                }
                return allow("provider call allowed under free/local policy", timeoutMillis = 240_000L, maxOutputBytes = 128 * 1024)
            }

            PolicyActionClass.NETWORK -> {
                if (request.networkTarget.isNullOrBlank()) return deny("network action requires target")
                if (localOnly) return deny("local-only mode blocks network actions")
                val service = request.metadata["integration"]
                if (networkOn() && request.actor == ActionActor.HumanOwner &&
                    IntegrationRegistry.owns(service, request.networkTarget)
                ) {
                    return allow("the owner switched the connected services on; $service was asked", timeoutMillis = 60_000L)
                }
                return approve("network action requires explicit integration ownership")
            }

            PolicyActionClass.DAEMON -> {
                return allow("local daemon control allowed", timeoutMillis = 30_000L, maxOutputBytes = 64 * 1024)
            }

            PolicyActionClass.QUEUE -> {
                return allow("durable queue action allowed", timeoutMillis = 30_000L, maxOutputBytes = 64 * 1024)
            }
        }
    }

    private fun forbiddenPath(raw: String): Boolean {
        val normalized = raw.replace('\\', '/').trim()
        if (normalized.isBlank()) return false
        val repositoryRelative = runCatching {
            val path = Path.of(raw)
            val absolute = if (path.isAbsolute) path.normalize() else repoRoot.resolve(path).normalize()
            repoRoot.relativize(absolute).toString().replace('\\', '/')
        }.getOrNull()
        val candidates = sequenceOf(normalized, repositoryRelative).filterNotNull()
        if (candidates.any { it == ".git" || it.startsWith(".git/") }) return true
        if (candidates.any { it == ".atropos/secrets" || it.startsWith(".atropos/secrets/") }) return true
        if (candidates.any { it == "build" || it.startsWith("build/") }) return true
        if (candidates.any { it == ".gradle" || it.startsWith(".gradle/") }) return true
        if (candidates.any { it.endsWith(".jar") || it.endsWith(".class") }) return true
        return false
    }

    private fun containsNestedShellInvocation(command: List<String>): Boolean {
        val normalized = command.map { it.trim().lowercase() }
        return normalized.zipWithNext().any { (executable, argument) ->
            executable in setOf("sh", "bash", "zsh", "dash", "fish") && argument == "-c"
        } || normalized.zipWithNext().any { (executable, argument) ->
            executable == "cmd" && argument == "/c"
        }
    }

    fun isPermittedCompilerBinary(command: List<String>): Boolean {
        if (command.isEmpty()) return false
        val executable = command[0].trim().replace("\\", "/").substringAfterLast("/").lowercase()
        val whitelist = setOf(
            "cargo", "rustc", "go", "node", "tsc", "npm", "pnpm",
            "python", "python3", "mypy", "ruff", "pytest", "gradle", "gradlew", "kotlinc"
        )
        return executable in whitelist
    }

    private fun nextId(): String = "policy-" + UUID.randomUUID().toString().take(12)

    fun globalByteCeiling(isFactoryMode: Boolean = false): Int = GlobalByteCeilingPolicy.resolveByteCeiling(isFactoryMode)

    private companion object {
        val destructiveTokens = setOf("rm", "mkfs", "shutdown", "reboot", "dd")
        val shellControlOperators = listOf("&&", "||", ";", "|", ">", "<", "`", "\$(")
        val networkTokens = listOf("curl ", "wget ", "ssh ", "scp ", "nc ", "ncat ", "netcat ")
    }
}

object GlobalByteCeilingPolicy {
    const val DEFAULT_MAX_OUTPUT_BYTES = 256 * 1024
    const val FACTORY_MODE_MAX_OUTPUT_BYTES = 64 * 1024 * 1024

    fun resolveByteCeiling(isFactoryMode: Boolean = false): Int {
        val maxMemory = Runtime.getRuntime().maxMemory()
        val base = if (isFactoryMode) FACTORY_MODE_MAX_OUTPUT_BYTES else DEFAULT_MAX_OUTPUT_BYTES
        return base.coerceAtMost((maxMemory / 8).coerceAtLeast(DEFAULT_MAX_OUTPUT_BYTES.toLong()).toInt())
    }
}


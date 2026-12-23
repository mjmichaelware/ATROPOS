package atropos.core.provider

import atropos.core.AtroposConfig
import atropos.core.paid.EmergencyPaidGate
import atropos.core.security.CredentialBootstrap
import atropos.core.security.CredentialVault
import atropos.core.security.TokenIsolationVault
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import org.json.JSONObject

enum class CheapProviderHealth { HEALTHY, UNHEALTHY, UNTESTED }

data class DiscoveredProvider(
    val providerId: String,
    val health: CheapProviderHealth,
    val matchedEnvNames: List<String> = emptyList(),
    val disabled: Boolean = false,
    val preferred: Boolean = false,
    val preferenceRank: Int = Int.MAX_VALUE
)

/** Local-only provider inventory. It persists labels and state, never values. */
class ProviderOnboardingService(
    /** Null selects the installed user-local config root; tests/workspace callers may pin a root. */
    private val root: Path? = null,
    private val environment: Map<String, String> = System.getenv(),
    private val registry: ProviderDescriptorRegistry = StaticProviderDescriptorRegistry(),
    /** Whether a provider answered with its models since this program started. */
    private val hasAnswered: (String) -> Boolean = ModelDiscoveryEngine::hasDiscoveredModels
) {
    private val configRoot = root?.resolve(".atropos") ?: AtroposConfig.configRoot()
    private val configDir = configRoot.resolve("provider").normalize()
    private val configFile = configDir.resolve("providers.json")
    private val localVault = TokenIsolationVault(configRoot.resolve("secrets"))
    private val credentialVault = CredentialVault(configRoot.resolve("credentials"), environment)
    private val aliasPrefixes = mapOf(
        "anthropic" to listOf("CLAUDE_"),
        "xai" to listOf("GROK_"),
        "openai" to listOf("OPENAI_"),
        "gemini" to listOf("GOOGLE_GEMINI_"),
        "azure_openai" to listOf("AZURE_OPENAI_"),
        "aws_bedrock" to listOf("AWS_")
    )

    fun refresh(): List<DiscoveredProvider> {
        val prior = readConfig()
        val ids = (registry.getAll().map { it.id } + genericProviderIds()).distinct()
        val records = ids.map { id ->
            val descriptorEnv = registry.getById(id)?.requiredEnv.orEmpty()
            val knownNames = ProviderEnvironmentAliases.forProvider(id, descriptorEnv)
            val names = (knownNames.filter { !environment[it].isNullOrBlank() } +
                knownNames.filter(::localSecretPresent) +
                environment.keys.filter { key ->
                    genericProviderKeyMatches(key, id) && !environment[key].isNullOrBlank()
                } + aliasPrefixes[id].orEmpty().flatMap { prefix ->
                    environment.keys.filter {
                        it.startsWith(prefix, ignoreCase = true) && !environment[it].isNullOrBlank()
                    }
                }).distinct()
            val descriptor = registry.getById(id)
            val hasCredential = names.any(::looksLikeCredentialName)
            val malformedCredential = names.any(::malformedEnvironmentCredential)
            val health = when {
                prior[id]?.disabled == true -> CheapProviderHealth.UNHEALTHY
                descriptor == null -> CheapProviderHealth.UNTESTED
                malformedCredential -> CheapProviderHealth.UNHEALTHY
                hasAnswered(id) -> CheapProviderHealth.HEALTHY
                hasCredential -> CheapProviderHealth.HEALTHY
                names.isNotEmpty() -> CheapProviderHealth.UNTESTED
                else -> CheapProviderHealth.UNTESTED
            }
            val priorRank = prior[id]?.preferenceRank ?: Int.MAX_VALUE
            DiscoveredProvider(
                id,
                health,
                names.distinct().sorted(),
                prior[id]?.disabled == true,
                prior[id]?.preferred == true,
                if (prior[id]?.preferred == true && priorRank == Int.MAX_VALUE) 0 else priorRank
            )
        }
        writeConfig(records)
        return records.sortedWith(compareBy<DiscoveredProvider> { preferenceKey(it) }.thenBy { it.providerId })
    }

    fun list(): List<DiscoveredProvider> = readConfig().values.sortedWith(
        compareBy<DiscoveredProvider> { preferenceKey(it) }.thenBy { it.providerId }
    )
        .ifEmpty { refresh() }

    fun healthyProviderIds(): Set<String> = list().filter { it.health == CheapProviderHealth.HEALTHY && !it.disabled }
        .map { it.providerId }.toSet()

    /** The healthy ones that can be asked something: a storage or build service with a key answers nothing. */
    fun answeringProviderIds(): Set<String> = healthyProviderIds().filter(::answers).toSet()

    private fun answers(providerId: String): Boolean = registry.getById(providerId)?.hasCapability(ApiCapability.CHAT) == true

    /** Persisted operator preference, limited to configured healthy providers. */
    fun preferredProviderIds(): List<String> = list()
        .filter { it.health == CheapProviderHealth.HEALTHY && !it.disabled && it.preferred }
        .sortedWith(compareBy<DiscoveredProvider> { preferenceKey(it) }.thenBy { it.providerId })
        .map { it.providerId }

    fun prefer(providerId: String): List<DiscoveredProvider> {
        val current = list()
        val target = current.firstOrNull { it.providerId == providerId }
            ?: error("unknown provider: $providerId")
        require(target.health == CheapProviderHealth.HEALTHY && !target.disabled) {
            "provider must be healthy and enabled before it can be preferred: $providerId"
        }
        val priorPreferred = current
            .filter { it.preferred && it.providerId != providerId }
            .sortedWith(compareBy<DiscoveredProvider> { preferenceKey(it) }.thenBy { it.providerId })
            .map { it.providerId }
        val ranks = (listOf(providerId) + priorPreferred).distinct().withIndex().associate { it.value to it.index }
        val updated = current.map { record ->
            val rank = ranks[record.providerId] ?: Int.MAX_VALUE
            record.copy(preferred = rank != Int.MAX_VALUE, preferenceRank = rank)
        }
        writeConfig(updated)
        return updated
    }

    fun disable(providerId: String): List<DiscoveredProvider> {
        require(providerId in list().map { it.providerId }) { "unknown provider: $providerId" }
        val updated = list().map { if (it.providerId == providerId) it.copy(disabled = true) else it }
        writeConfig(updated)
        return updated
    }

    /** Re-enables one provider and immediately reclassifies its current inputs. */
    fun enable(providerId: String): List<DiscoveredProvider> {
        val current = list()
        require(providerId in current.map { it.providerId }) { "unknown provider: $providerId" }
        writeConfig(current.map { if (it.providerId == providerId) it.copy(disabled = false) else it })
        return refresh()
    }

    /**
     * Records the result of an explicitly requested live probe in the same
     * metadata store used by refresh and RoutePolicy.  This never stores the
     * probe credential or response body; it only changes the cheap health
     * classification so a failed live test cannot remain routable.
     */
    fun recordLiveTest(providerId: String, healthy: Boolean): List<DiscoveredProvider> {
        val current = list()
        require(providerId in current.map { it.providerId }) { "unknown provider: $providerId" }
        val updated = current.map { record ->
            if (record.providerId == providerId && !record.disabled) {
                record.copy(health = if (healthy) CheapProviderHealth.HEALTHY else CheapProviderHealth.UNHEALTHY)
            } else record
        }
        writeConfig(updated)
        return updated
    }

    fun connectToVault(providerId: String, secret: String, envName: String = defaultEnvName(providerId)): Path {
        require(registry.getById(providerId) != null) { "unknown provider: $providerId" }
        require(secret.isNotBlank()) { "provider secret must not be blank" }
        val path = localVault.writeSecret(envName, secret)
        // Also persist to config.json for AtroposConfig.load() to pick up
        updateConfigJson(providerId, secret)
        // The running program knows its keys from memory; without this the new one counts only after a restart.
        if (root == null) {
            CredentialBootstrap.get().remember(envName, secret)
            ModelDiscoveryEngine.unprune(providerId)
        }
        refresh()
        return path
    }

    private fun updateConfigJson(providerId: String, secret: String) {
        val configPath = configRoot.resolve("config.json").toFile()
        val json = if (configPath.exists()) configPath.readText() else "{}"
        val jsonObject = JSONObject(json)
        val keyName = when (providerId.lowercase()) {
            "groq" -> "groq_api_key"
            "openai" -> "openai_api_key"
            "anthropic" -> "anthropic_api_key"
            "xai" -> "xai_api_key"
            else -> "${providerId.lowercase()}_api_key"
        }
        jsonObject.put(keyName, secret)
        val parent = configPath.toPath().parent
        Files.createDirectories(parent)
        // A temporary file belongs to its owner alone from the start, and keeps that when it is moved.
        val written = Files.writeString(Files.createTempFile(parent, "config", ".tmp"), jsonObject.toString(2), StandardCharsets.UTF_8)
        Files.move(written, configPath.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    fun defaultEnvName(providerId: String): String =
        ProviderEnvironmentAliases.forProvider(providerId, registry.getById(providerId)?.requiredEnv.orEmpty())
            .firstOrNull() ?: "${providerId.uppercase()}_API_KEY"

    fun render(): String = buildString {
        val rows = list()
        val healthy = rows.count { it.health == CheapProviderHealth.HEALTHY && !it.disabled }
        appendLine("PROVIDERS")
        appendLine("  discovered=${rows.size} healthy=$healthy disabled=${rows.count { it.disabled }}")
        rows.forEach { record ->
            appendLine("  ${record.providerId} health=${record.health.name.lowercase()} " +
                "keys=${record.matchedEnvNames.joinToString(",").ifBlank { "none" }} " +
                "${if (record.preferred) "preferred " else ""}${if (record.disabled) "disabled" else ""}".trim())
        }
        if (rows.none { answers(it.providerId) && it.health == CheapProviderHealth.HEALTHY && !it.disabled }) {
            appendLine("  no healthy providers; set one key, for example: export GROQ_API_KEY=…, or start Ollama")
        }
    }.trimEnd()

    /**
     * Compact startup projection. Discovery owns the inventory; routing still
     * owns the actual provider ordering. This line intentionally exposes only
     * healthy, enabled identifiers so launch never prints a provider wall or
     * any credential material.
     */
    fun renderLaunchSummary(refresh: Boolean = false): String {
        val rows = if (refresh) refresh() else list()
        // Services without a model stay available to route policy, but a line
        // that says who will answer must not name them.
        val healthy = rows.filter {
            answers(it.providerId) && it.health == CheapProviderHealth.HEALTHY && !it.disabled
        }
        val candidateIds = healthy.map { it.providerId }
        val cascade = ProviderCascadeOrder.order(candidateIds, registry)
        val candidates = cascade.joinToString(" -> ").ifBlank { "none" }
        val paidApproval = healthy
            .map { it.providerId }
            .filter { registry.getById(it)?.isPaid() == true }
            .joinToString(" -> ")
        return buildString {
            append("providers: discovered=${rows.size} healthy=${healthy.size} ")
            append("cascade_candidates=$candidates")
            if (paidApproval.isNotBlank()) append(" paid_approval=$paidApproval")
            if (healthy.isEmpty()) {
                append("; no healthy providers; set one key, for example: export GROQ_API_KEY=…, or start Ollama")
            }
        }
    }

    private fun readConfig(): Map<String, DiscoveredProvider> {
        if (!Files.isRegularFile(configFile)) return emptyMap()
        val objectPattern = Regex("\\{\\\"id\\\":\\\"([^\"]+)\\\",\\\"health\\\":\\\"([^\"]+)\\\",\\\"env\\\":\\\"([^\"]*)\\\",\\\"disabled\\\":(true|false),\\\"preferred\\\":(true|false)(?:,\\\"rank\\\":(-?\\d+))?\\}")
        return objectPattern.findAll(Files.readString(configFile)).mapNotNull { match ->
            val groups = match.groupValues
            val id = groups[1]
            val health = groups[2]
            val env = groups[3]
            val disabled = groups[4]
            val preferred = groups[5]
            val rank = groups.getOrNull(6)?.toIntOrNull() ?: Int.MAX_VALUE
            runCatching {
                id to DiscoveredProvider(
                    id,
                    CheapProviderHealth.valueOf(health),
                    env.split(',').filter { it.isNotBlank() },
                    disabled.toBoolean(),
                    preferred.toBoolean(),
                    rank
                )
            }.getOrNull()
        }.toMap()
    }

    private fun writeConfig(records: List<DiscoveredProvider>) {
        require(configFile.startsWith(configRoot.toAbsolutePath().normalize())) { "provider config escaped local root" }
        Files.createDirectories(configDir)
        val temp = Files.createTempFile(configDir, "providers", ".tmp")
        val content = records.sortedBy { it.providerId }.joinToString(",", prefix = "[", postfix = "]\n") { record ->
            "{\"id\":\"${json(record.providerId)}\",\"health\":\"${record.health.name}\",\"env\":\"${json(record.matchedEnvNames.joinToString(","))}\",\"disabled\":${record.disabled},\"preferred\":${record.preferred},\"rank\":${record.preferenceRank}}"
        } + "\n"
        Files.writeString(temp, content)
        try { Files.move(temp, configFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE) }
        catch (_: Exception) { Files.move(temp, configFile, StandardCopyOption.REPLACE_EXISTING) }
    }

    private fun json(value: String): String = value.replace("\\", "\\\\").replace("\"", "\\\"")

    private fun preferenceKey(record: DiscoveredProvider): Int =
        if (record.preferred && record.preferenceRank == Int.MAX_VALUE) 0 else record.preferenceRank

    private fun genericProviderKeyMatches(key: String, providerId: String): Boolean {
        if (!key.startsWith("ATROPOS_PROVIDER_", ignoreCase = true)) return false
        val suffix = key.substring("ATROPOS_PROVIDER_".length)
        val providerPrefix = providerId.substringBefore('_')
        return suffix.equals(providerId, ignoreCase = true) ||
            suffix.startsWith("${providerId}_", ignoreCase = true) ||
            suffix.startsWith("${providerPrefix}_", ignoreCase = true)
    }

    /**
     * Surface operator-configured generic namespace entries even when this
     * build has no descriptor/adapter for them. They remain UNTESTED and are
     * therefore excluded from routing; silently dropping the key would make
     * onboarding look successful while providing no actionable explanation.
     */
    private fun genericProviderIds(): List<String> = environment.keys
        .asSequence()
        .filter { it.startsWith("ATROPOS_PROVIDER_", ignoreCase = true) }
        .filterNot { key ->
            registry.getAll().any { descriptor ->
                ProviderEnvironmentAliases.forProvider(descriptor.id, descriptor.requiredEnv)
                    .any { it.equals(key, ignoreCase = true) }
            }
        }
        .map { it.substring("ATROPOS_PROVIDER_".length).substringBefore('_') }
        .map(String::lowercase)
        .filter { it.matches(Regex("[a-z0-9][a-z0-9-]{0,63}")) }
        .distinct()
        .toList()

    private fun localSecretPresent(name: String): Boolean =
        credentialVault.has(name) ||
            runCatching { !localVault.readSecret(name).isNullOrBlank() }.getOrDefault(false)

    private fun looksLikeCredentialName(name: String): Boolean {
        val normalized = name.uppercase()
        return normalized.contains("API_KEY") ||
            normalized.endsWith("_KEY") ||
            normalized.endsWith("_TOKEN") ||
            normalized == "AWS_ACCESS_KEY_ID" ||
            normalized == "AWS_SECRET_ACCESS_KEY"
    }

    /**
     * Cheap shape validation only. It deliberately does not inspect prefixes,
     * lengths, or provider-specific formats: those rules change and would
     * misclassify valid tokens. Control characters cannot be valid shell/env
     * credential values and are safe to reject without logging the value.
     */
    private fun malformedEnvironmentCredential(name: String): Boolean {
        if (!looksLikeCredentialName(name)) return false
        val value = environment[name] ?: return false
        return value.any { it == '\n' || it == '\r' || it.isISOControl() }
    }
}

data class ProviderApprovalCard(val providerId: String, val model: String?, val reason: String, val estimatedRisk: String) {
    fun render(): String = "PAID APPROVAL REQUIRED provider=$providerId model=${model ?: "default"} reason=$reason risk=$estimatedRisk; approve explicitly before continuing"
}

class ProviderPolicyGate(
    private val registry: ProviderDescriptorRegistry = StaticProviderDescriptorRegistry(),
    private val healthy: () -> Set<String>,
    private val paidGate: EmergencyPaidGate = EmergencyPaidGate(),
    private val localOnly: Boolean = AtroposConfig.load().runtime.localOnly
) {
    fun freeCascade(capability: ApiCapability): List<ProviderDescriptor> = registry.getByCapability(capability)
        .filter { it.id in healthy() && it.billingClass() != BillingClass.PAID }
        .sortedWith(compareBy({ it.quotaTier }, { it.id }))

    fun paidApproval(capability: ApiCapability, reason: String): ProviderApprovalCard? = registry.getByCapability(capability)
        .firstOrNull { it.id in healthy() && !localOnly && it.billingClass() == BillingClass.PAID && !paidGate.isProviderUnlocked(it.id) }
        ?.let { ProviderApprovalCard(it.id, null, reason, "paid request and quota risk") }

    fun requirePaidApproval(providerId: String) {
        check(paidGate.isProviderUnlocked(providerId)) { "paid provider blocked until explicit approval: $providerId" }
    }

    /**
     * The single eligibility predicate for callers that dispatch work rather
     * than ordinary chat. A worker must not recreate free/local/paid rules
     * beside RoutePolicy: it asks this gate whether the capability is allowed,
     * including localOnly and an explicit paid unlock.
     */
    fun isEligible(providerId: String, capability: ApiCapability): Boolean {
        val descriptor = registry.getById(providerId) ?: return false
        if (providerId !in healthy()) return false
        // All providers are equal - no special local-only mode
        return if (descriptor.isPaid()) {
            paidGate.isProviderUnlocked(providerId)
        } else {
            freeCascade(capability).any { it.id == providerId }
        }
    }
}

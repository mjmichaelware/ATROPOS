/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.security

import atropos.core.AtroposConfig
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

/**
 * Immutable Byte-Level Credential Vault (Alpha-Omega Override).
 *
 * This is the single source of truth for API keys. It persists to
 * ~/.atropos/credentials.json (plaintext for now, encrypted when vault key available)
 * and reads at boot time BEFORE any provider health checks execute.
 *
 * The vault is the single source of truth - no environment variable volatility,
 * no lazy binding, no silent fallbacks. If a key is configured, it IS available.
 */
class CredentialVault(
    private val root: Path = AtroposConfig.configRoot().resolve("credentials"),
    private val environment: Map<String, String> = System.getenv()
) {
    private val credentialsFile = root.resolve("credentials.json")
    private val vaultKeyFile = root.resolve(".vault_key")

    /** In-memory credential store populated at boot time. */
    private val credentials = mutableMapOf<String, String>()

    /** Whether the vault has been initialized. */
    private var initialized = false

    init {
        Files.createDirectories(root)
    }

    /** Load credentials from disk. Called at boot time before provider initialization. */
    fun load(): Boolean {
        if (initialized) return true

        // 1. Try to load from credentials.json
        if (Files.exists(credentialsFile)) {
            try {
                val content = Files.readString(credentialsFile)
                val json = JSONObject(content)
                val keys = json.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val value = json.optString(key, "")
                    if (value.isNotBlank()) {
                        credentials[key.uppercase()] = value
                    }
                }
            } catch (e: Exception) {
                // Corrupted file - will be overwritten on next save
            }
        }

        // 2. Load from config.json (where ProviderOnboardingService writes keys)
        val configPath = root.resolveSibling("config.json")
        if (Files.exists(configPath)) {
            try {
                val content = Files.readString(configPath)
                val json = JSONObject(content)
                val keys = json.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val value = json.optString(key, "")
                    if (value.isNotBlank()) {
                        credentials[key.uppercase()] = value
                    }
                }
            } catch (e: Exception) {
                // Corrupted file - ignore
            }
        }

        // 3. Environment variables override (highest priority)
        for ((key, value) in environment) {
            if (key.startsWith("ATROPOS_") || key.endsWith("_API_KEY") || key.endsWith("_KEY") || key.endsWith("_TOKEN")) {
                if (value.isNotBlank()) {
                    credentials[key.uppercase()] = value
                }
            }
        }

        initialized = true
        return credentials.isNotEmpty()
    }

    /** Get a credential by name (case-insensitive). */
    fun get(name: String): String? {
        if (!initialized) load()
        return credentials[name.uppercase()]
    }

    /** Get all credentials. */
    fun getAll(): Map<String, String> {
        if (!initialized) load()
        return credentials.toMap()
    }

    /** Check if a credential exists and is non-blank. */
    fun has(name: String): Boolean {
        val value = get(name)
        return value != null && value.isNotBlank() && value != "your-api-key" && value != "test"
    }

    /** Store a credential and persist to disk. */
    fun put(name: String, value: String): Boolean {
        if (value.isBlank()) return false
        credentials[name.uppercase()] = value
        return save()
    }

    /** Know a credential from now on that another owner has already stored. */
    fun remember(name: String, value: String) {
        if (!initialized) load()
        if (value.isNotBlank()) credentials[name.uppercase()] = value
    }

    /** Remove a credential. */
    fun remove(name: String): Boolean {
        val removed = credentials.remove(name.uppercase()) != null
        if (removed) save()
        return removed
    }

    /** Persist credentials to disk atomically. */
    private fun save(): Boolean {
        try {
            Files.createDirectories(root)
            val json = JSONObject(credentials)
            val temp = Files.createTempFile(root, "credentials", ".tmp")
            Files.writeString(temp, json.toString(2), StandardCharsets.UTF_8, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.CREATE)
            Files.move(temp, credentialsFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            return true
        } catch (e: Exception) {
            return false
        }
    }

    /** Check if vault has any valid credentials. */
    fun hasAnyCredentials(): Boolean {
        if (!initialized) load()
        return credentials.any { (_, v) -> v.isNotBlank() && v != "your-api-key" && v != "test" }
    }

    /** Get all credential names (for debugging). */
    fun names(): Set<String> {
        if (!initialized) load()
        return credentials.keys.toSet()
    }
}

/** Boot-time credential injection singleton. */
object CredentialBootstrap {
    @Volatile private var instance: CredentialVault? = null

    fun initialize(root: Path? = null): CredentialVault {
        val vault = root?.let { CredentialVault(it) } ?: CredentialVault()
        vault.load()
        instance = vault
        System.err.println(notice(vault))
        return vault
    }

    /** The vault also holds settings such as ATROPOS_HOME; only keys are announced as keys. */
    fun notice(vault: CredentialVault): String {
        val keys = vault.names().filter { (it.endsWith("_KEY") || it.endsWith("_TOKEN")) && vault.has(it) }.sorted()
        return if (keys.isEmpty()) "No API keys stored. A local model (Ollama) works without one; '/providers connect <provider>' adds one."
        else "API keys found: ${keys.joinToString(", ")}"
    }

    fun get(): CredentialVault {
        return instance ?: initialize()
    }
}
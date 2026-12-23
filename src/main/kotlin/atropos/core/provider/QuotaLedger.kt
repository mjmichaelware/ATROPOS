package atropos.core.provider

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import atropos.core.AtroposConfig
import atropos.core.security.CredentialBootstrap

object ProviderQuotaPaths {
    fun defaultLedger(): File = AtroposConfig.configRoot().resolve("provider/quota-ledger.tsv").toFile()
}

data class ProviderQuotaRecord(
    val providerId: String,
    val costMode: CostMode,
    val quotaWeight: Int,
    val configured: Boolean = false,
    val verified: Boolean = false,
    val state: ProviderAvailabilityState = ProviderAvailabilityState.UNKNOWN,
    val usedRequests: Int = 0,
    val usedTokens: Int = 0,
    val remainingRequests: Int? = null,
    val remainingTokens: Int? = null,
    val resetAtEpochMs: Long? = null,
    val cooldownUntilEpochMs: Long? = null,
    val lastErrorClass: String? = null,
    val lastErrorSummary: String? = null,
    val latencyMsAvg: Long? = null,
    val successScore: Double = 0.0,
    val verifiedPredicateCount: Int = 0,
    val verifiedPredicateTokens: Int = 0,
    val paidLocked: Boolean = costMode == CostMode.PAID_LOCKED
) {
    val costPerVerifiedPredicateTokens: Double?
        get() = verifiedPredicateCount.takeIf { it > 0 }?.let {
            verifiedPredicateTokens.toDouble() / it
        }

    fun availableAt(nowEpochMs: Long): Boolean =
        when (state) {
            ProviderAvailabilityState.READY,
            ProviderAvailabilityState.DEGRADED,
            ProviderAvailabilityState.UNKNOWN -> true
            ProviderAvailabilityState.COOLDOWN -> cooldownUntilEpochMs?.let { it <= nowEpochMs } ?: false
            ProviderAvailabilityState.EXHAUSTED_UNTIL_RESET -> resetAtEpochMs?.let { it <= nowEpochMs } ?: false
            ProviderAvailabilityState.AUTH_FAILED,
            ProviderAvailabilityState.BILLING_REQUIRED,
            ProviderAvailabilityState.OFFLINE,
            ProviderAvailabilityState.DISABLED -> false

            // Not time-based. No amount of waiting restores a model that was
            // withdrawn, so this is unavailable here -- Source Doc 2 §7's
            // "try provider alternate model, then fallback" is an explicit
            // step the router takes, not a state that heals on its own.
            ProviderAvailabilityState.MODEL_MISSING -> false
        }
}

enum class CascadeTier {
    LOCAL_FIRST,
    FREE_READY,
    FREE_FALLBACK,
    OFFLINE,
    PAID_EMERGENCY
}

interface QuotaLedger {
    fun get(providerId: String): ProviderQuotaRecord?
    fun put(record: ProviderQuotaRecord)
    fun all(): List<ProviderQuotaRecord>
    fun recordSuccess(providerId: String, usage: ProviderUsage, nowEpochMs: Long = System.currentTimeMillis())
    fun recordVerifiedPredicate(
        providerId: String,
        predicateId: String,
        usage: ProviderUsage,
        nowEpochMs: Long = System.currentTimeMillis()
    )
    fun recordFailure(providerId: String, failure: ProviderFailure, nowEpochMs: Long = System.currentTimeMillis())

    /**
     * SD7-T2-024: Economic cascade governance:
     * Cascade: local-first → free-ready → free-fallback → offline → paid emergency via explicit unlock.
     */
    fun resolveCascadeTier(providerId: String, isPaidUnlocked: Boolean): CascadeTier {
        val record = get(providerId)
        val isLocal = providerId.equals("ollama", ignoreCase = true)
        val isPaid = record?.costMode == CostMode.PAID_LOCKED || record?.paidLocked == true
        return when {
            isLocal -> CascadeTier.LOCAL_FIRST
            isPaid && isPaidUnlocked -> CascadeTier.PAID_EMERGENCY
            record?.state == ProviderAvailabilityState.READY -> CascadeTier.FREE_READY
            record?.state == ProviderAvailabilityState.DEGRADED -> CascadeTier.FREE_FALLBACK
            else -> CascadeTier.OFFLINE
        }
    }
}

class InMemoryQuotaLedger(seed: List<ProviderQuotaRecord> = emptyList()) : QuotaLedger {
    private val records = linkedMapOf<String, ProviderQuotaRecord>()
    init { seed.forEach { put(it) } }
    override fun get(providerId: String) = records[providerId]
    override fun put(record: ProviderQuotaRecord) { records[record.providerId] = record }
    override fun all() = records.values.toList()
    override fun recordSuccess(providerId: String, usage: ProviderUsage, nowEpochMs: Long) {
        val current = records[providerId] ?: return
        val oldAvg = current.latencyMsAvg ?: usage.latencyMs
        records[providerId] = current.copy(
            verified = true,
            state = ProviderAvailabilityState.READY,
            usedRequests = current.usedRequests + 1,
            usedTokens = current.usedTokens + usage.inputTokens + usage.outputTokens,
            remainingRequests = usage.remainingRequests ?: current.remainingRequests,
            remainingTokens = usage.remainingTokens ?: current.remainingTokens,
            latencyMsAvg = ((oldAvg + usage.latencyMs) / 2).coerceAtLeast(0),
            successScore = (current.successScore + 0.1).coerceAtMost(1.0),
            cooldownUntilEpochMs = null,
            resetAtEpochMs = null,
            lastErrorClass = null,
            lastErrorSummary = null
        )
    }
    override fun recordVerifiedPredicate(
        providerId: String,
        predicateId: String,
        usage: ProviderUsage,
        nowEpochMs: Long
    ) {
        require(predicateId.isNotBlank()) { "verified predicate id must not be blank" }
        val current = records[providerId] ?: return
        records[providerId] = current.copy(
            verifiedPredicateCount = current.verifiedPredicateCount + 1,
            verifiedPredicateTokens = current.verifiedPredicateTokens +
                usage.inputTokens + usage.outputTokens
        )
    }
    override fun recordFailure(providerId: String, failure: ProviderFailure, nowEpochMs: Long) {
        val current = records[providerId] ?: return
        // How long to wait after which failure is decided in one place. Without it a timeout was stored
        // as waiting with no end, and the provider was never used again.
        records[providerId] = ProviderFailureClassifier(nowEpochMs = { nowEpochMs })
            .classify(current, failure)
            .copy(
                lastErrorClass = failure.type.name.lowercase(),
                lastErrorSummary = ProviderRedactor.redact(failure.cleanSummary)
            )
    }
}

class FileQuotaLedger(private val file: File, seed: List<ProviderQuotaRecord> = emptyList()) : QuotaLedger {
    private val memory = InMemoryQuotaLedger(mergeSeed(load(file), seed))
    init { persist() }
    override fun get(providerId: String) = memory.get(providerId)
    override fun put(record: ProviderQuotaRecord) { memory.put(record); persist() }
    override fun all() = memory.all()
    override fun recordSuccess(providerId: String, usage: ProviderUsage, nowEpochMs: Long) { memory.recordSuccess(providerId, usage, nowEpochMs); persist() }
    override fun recordVerifiedPredicate(providerId: String, predicateId: String, usage: ProviderUsage, nowEpochMs: Long) { memory.recordVerifiedPredicate(providerId, predicateId, usage, nowEpochMs); persist() }
    override fun recordFailure(providerId: String, failure: ProviderFailure, nowEpochMs: Long) { memory.recordFailure(providerId, failure, nowEpochMs); persist() }
    private fun persist() {
        file.parentFile?.mkdirs()
        val content = memory.all().joinToString("\n") { r ->
            listOf(
                r.providerId,
                r.costMode.name,
                r.quotaWeight,
                r.configured,
                r.verified,
                r.state.name,
                r.usedRequests,
                r.usedTokens,
                r.cooldownUntilEpochMs ?: "",
                r.resetAtEpochMs ?: "",
                r.lastErrorClass ?: "",
                r.lastErrorSummary ?: "",
                r.successScore,
                r.paidLocked,
                r.remainingRequests ?: "",
                r.remainingTokens ?: "",
                r.latencyMsAvg ?: "",
                r.verifiedPredicateCount,
                r.verifiedPredicateTokens
            ).joinToString("\t") { value ->
                value.toString().replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')
            }
        } + "\n"
        atomicWrite(file, content)
    }
    companion object {
        private fun mergeSeed(
            persisted: List<ProviderQuotaRecord>,
            seed: List<ProviderQuotaRecord>
        ): List<ProviderQuotaRecord> {
            val fresh = seed.associateBy { it.providerId }
            val persistedIds = persisted.mapTo(mutableSetOf()) { it.providerId }
            // A key that was added after the row was written counts from now on.
            return persisted.map { row ->
                val now = fresh[row.providerId]?.takeIf { it.configured && !row.configured } ?: return@map row
                row.copy(
                    configured = true,
                    verified = now.verified,
                    state = if (row.state == ProviderAvailabilityState.UNKNOWN) now.state else row.state
                )
            } + seed.filterNot { it.providerId in persistedIds }
        }

        fun seedFromDescriptors(registry: ProviderDescriptorRegistry) =
            registry.getAll().map(::seedOf)

        /** What is known of a provider before it was ever asked: whether every key it needs is there. */
        fun seedOf(descriptor: ProviderDescriptor): ProviderQuotaRecord {
            val vault = CredentialBootstrap.get()
            val hasKeys = descriptor.requiredEnv.isNotEmpty() &&
                descriptor.requiredEnv.all { required ->
                    ProviderEnvironmentAliases.names(required).any { vault.has(it) || !System.getenv(it).isNullOrBlank() }
                }
            return ProviderQuotaRecord(
                providerId = descriptor.id,
                costMode = descriptor.costMode,
                quotaWeight = descriptor.quotaTier,
                configured = hasKeys,
                verified = hasKeys,
                state = if (hasKeys) ProviderAvailabilityState.READY else ProviderAvailabilityState.UNKNOWN,
                paidLocked = descriptor.isPaid()
            )
        }

        /** Older files hold waits with no end. Those providers are tried again instead of never. */
        private fun endableWait(state: ProviderAvailabilityState, cooldownUntil: Long?, resetAt: Long?): ProviderAvailabilityState {
            val endless = state == ProviderAvailabilityState.COOLDOWN && cooldownUntil == null ||
                state == ProviderAvailabilityState.EXHAUSTED_UNTIL_RESET && resetAt == null
            return if (endless) ProviderAvailabilityState.DEGRADED else state
        }

        private fun load(file: File): List<ProviderQuotaRecord> {
            if (!file.exists()) return emptyList()
            return file.readLines().filter { it.isNotBlank() }.mapNotNull { line ->
                val p = line.split("\t")
                if (p.size < 14) return@mapNotNull null
                runCatching {
                    val cooldownUntil = p[8].toLongOrNull()
                    val resetAt = p[9].toLongOrNull()
                    ProviderQuotaRecord(
                        providerId = p[0],
                        costMode = CostMode.valueOf(p[1]),
                        quotaWeight = p[2].toInt(),
                        configured = p[3].toBoolean(),
                        verified = p[4].toBoolean(),
                        state = endableWait(ProviderAvailabilityState.valueOf(p[5]), cooldownUntil, resetAt),
                        usedRequests = p[6].toInt(),
                        usedTokens = p[7].toInt(),
                        remainingRequests = p.getOrNull(14)?.toIntOrNull(),
                        remainingTokens = p.getOrNull(15)?.toIntOrNull(),
                        resetAtEpochMs = resetAt,
                        cooldownUntilEpochMs = cooldownUntil,
                        lastErrorClass = p[10].ifBlank { null },
                        lastErrorSummary = p[11].ifBlank { null },
                        latencyMsAvg = p.getOrNull(16)?.toLongOrNull(),
                        successScore = p[12].toDoubleOrNull() ?: 0.0,
                        paidLocked = p[13].toBoolean(),
                        verifiedPredicateCount = p.getOrNull(17)?.toIntOrNull() ?: 0,
                        verifiedPredicateTokens = p.getOrNull(18)?.toIntOrNull() ?: 0
                    )
                }.getOrNull()
            }
        }
    }
}


data class QuotaBackupResult(
    val file: File,
    val records: Int
)

class QuotaLedgerBackup(
    private val registry: ProviderDescriptorRegistry = StaticProviderDescriptorRegistry(),
    private val root: File = File(".atropos/quota-backups"),
    private val source: File = ProviderQuotaPaths.defaultLedger()
) {
    fun backup(target: File = defaultBackupFile()): QuotaBackupResult {
        target.parentFile?.mkdirs()
        val content = if (source.isFile) source.readText() else {
            val rows = FileQuotaLedger.seedFromDescriptors(registry)
            rows.joinToString("\n") { record ->
                listOf(
                    record.providerId, record.costMode.name, record.quotaWeight,
                    record.configured, record.verified, record.state.name,
                    record.usedRequests, record.usedTokens,
                    record.cooldownUntilEpochMs ?: "", record.resetAtEpochMs ?: "",
                    record.lastErrorClass ?: "", record.lastErrorSummary ?: "",
                    record.successScore, record.paidLocked,
                    record.remainingRequests ?: "", record.remainingTokens ?: "",
                    record.latencyMsAvg ?: "", record.verifiedPredicateCount,
                    record.verifiedPredicateTokens
                ).joinToString("\t")
            } + "\n"
        }
        atomicWrite(target, content)
        return QuotaBackupResult(target, content.lineSequence().count { it.isNotBlank() })
    }

    fun restore(source: File): QuotaBackupResult {
        require(source.isFile) { "quota backup not found: ${source.path}" }
        val records = source.readLines().count { it.isNotBlank() }
        val restored = File(root, "restored-quota-ledger.tsv")
        restored.parentFile?.mkdirs()
        atomicWrite(restored, source.readText())
        return QuotaBackupResult(restored, records)
    }

    private fun defaultBackupFile(): File =
        File(root, "quota-ledger-${System.currentTimeMillis()}.tsv")
}

/** Reused by the live ledger and its backup/restore caller paths. */
private fun atomicWrite(file: File, content: String) {
    file.parentFile?.mkdirs()
    val target = file.toPath().toAbsolutePath().normalize()
    val parent = target.parent ?: error("atomic file has no parent directory: ${file.path}")
    val temporary = Files.createTempFile(parent, ".${file.name}.", ".tmp")
    try {
        Files.writeString(temporary, content)
        try {
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING)
        }
    } finally {
        Files.deleteIfExists(temporary)
    }
}

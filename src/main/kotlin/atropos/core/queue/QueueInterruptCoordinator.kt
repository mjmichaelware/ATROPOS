/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.queue

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import org.json.JSONArray
import org.json.JSONObject
import atropos.core.integration.McpEvidenceAndAuthorityPolicy

enum class InterruptMode {
    SOFT_TURN_HALT,
    HARD_PROCESS_KILL,
    DURABLE_QUEUE_FREEZE
}

data class QueueFreezeState(
    val isFrozen: Boolean,
    val frozenAtTimestamp: Long,
    val frozenReason: String?,
    val activeEntryIds: List<String>
)

/** Really stops a queued entry. False when it could not, or when there is no such entry. */
fun interface QueueInterrupter {
    fun interrupt(entryId: String, mode: InterruptMode, actorId: String): Boolean
}

/** Records every interrupt that was asked for, and answers whether the entry was really stopped. */
class QueueInterruptCoordinator(
    val repoRoot: Path,
    val ledgerPolicy: McpEvidenceAndAuthorityPolicy = McpEvidenceAndAuthorityPolicy(repoRoot),
    private val interrupter: QueueInterrupter? = null
) {
    private val freezeFile = repoRoot.resolve(FREEZE_FILE)

    fun executeSoftInterrupt(entryId: String, actorId: String): Boolean {
        ledgerPolicy.appendToLedger(
            toolName = "queue_soft_interrupt",
            callerId = actorId,
            payload = request(InterruptMode.SOFT_TURN_HALT, entryId)
        )
        return interrupter?.interrupt(entryId, InterruptMode.SOFT_TURN_HALT, actorId) == true
    }

    fun executeHardInterrupt(entryId: String, actorId: String): Boolean {
        ledgerPolicy.appendToLedger(
            toolName = "queue_hard_interrupt",
            callerId = actorId,
            payload = request(InterruptMode.HARD_PROCESS_KILL, entryId)
        )
        return interrupter?.interrupt(entryId, InterruptMode.HARD_PROCESS_KILL, actorId) == true
    }

    fun setQueueFreeze(frozen: Boolean, reason: String?, actorId: String): QueueFreezeState {
        val current = readFreezeState()
        val newState = QueueFreezeState(
            isFrozen = frozen,
            frozenAtTimestamp = if (frozen) System.currentTimeMillis() else 0L,
            frozenReason = reason,
            activeEntryIds = current.activeEntryIds
        )
        val json = JSONObject().apply {
            put("isFrozen", newState.isFrozen)
            put("frozenAtTimestamp", newState.frozenAtTimestamp)
            put("frozenReason", newState.frozenReason ?: JSONObject.NULL)
            put("activeEntryIds", JSONArray(newState.activeEntryIds))
        }
        Files.createDirectories(freezeFile.parent)
        val written = freezeFile.resolveSibling("${freezeFile.fileName}.partial")
        Files.writeString(written, json.toString(2))
        Files.move(written, freezeFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        ledgerPolicy.appendToLedger(
            toolName = "queue_freeze_state",
            callerId = actorId,
            payload = json.toString()
        )
        return newState
    }

    fun readFreezeState(): QueueFreezeState = freezeOf(repoRoot)

    private fun request(mode: InterruptMode, entryId: String): String =
        JSONObject().put("action", mode.name).put("entryId", entryId).toString()

    companion object {
        private const val FREEZE_FILE = ".atropos/queue/freeze_state.json"

        /** Reads only: whoever asks whether the queue is held leaves nothing behind. */
        fun freezeOf(repoRoot: Path): QueueFreezeState {
            val freezeFile = repoRoot.resolve(FREEZE_FILE)
            if (!Files.exists(freezeFile)) {
                return QueueFreezeState(false, 0L, null, emptyList())
            }
            return try {
                val raw = Files.readString(freezeFile)
                val json = JSONObject(raw)
                val entries = mutableListOf<String>()
                val arr = json.optJSONArray("activeEntryIds")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        entries.add(arr.getString(i))
                    }
                }
                QueueFreezeState(
                    isFrozen = json.getBoolean("isFrozen"),
                    frozenAtTimestamp = json.optLong("frozenAtTimestamp", 0L),
                    frozenReason = if (json.isNull("frozenReason")) null else json.optString("frozenReason"),
                    activeEntryIds = entries
                )
            } catch (_: Exception) {
                // Someone froze or unfroze this queue and the record is damaged: hold it until they say which.
                QueueFreezeState(true, 0L, "the freeze record cannot be read", emptyList())
            }
        }
    }
}

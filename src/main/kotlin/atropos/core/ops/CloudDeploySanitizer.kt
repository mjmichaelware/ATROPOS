/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.ops

import atropos.core.autonomy.RewardPenaltyStore
import atropos.core.security.IssuedKeyFormats
import atropos.core.security.RedactionFilter
import java.nio.file.Files
import java.nio.file.Path

/**
 * SD7-T-022: looks for secrets in exactly the files an upload would publish.
 *
 * Size, depth and file type make no difference: whatever is published is read to its end. One key
 * stops the upload and is recorded as a leak.
 */
object CloudDeploySanitizer {
    private const val PART = 1 shl 20

    /** Longer than any key, so one that lies across two parts is still seen whole. */
    private const val OVERLAP = 8_192

    /** Why [files] may not be published, or null. */
    fun leakIn(files: Map<String, Path>, record: (String) -> Unit = ::recordLeak): String? {
        for ((name, file) in files) {
            val kind = secretIn(file) ?: continue
            return "$name holds a $kind".also(record)
        }
        return null
    }

    private fun secretIn(file: Path): String? {
        Files.newInputStream(file).use { input ->
            var tail = ""
            while (true) {
                val bytes = input.readNBytes(PART)
                if (bytes.isEmpty()) return null
                // One byte, one character: any file can be read this way, and keys are plain ASCII.
                val text = tail + bytes.toString(Charsets.ISO_8859_1)
                IssuedKeyFormats.find(text)?.let { return it }
                RedactionFilter.defaultRegistry.findLeaks(text).firstOrNull()?.let { return "key of this machine ($it)" }
                tail = text.takeLast(OVERLAP)
            }
        }
    }

    private fun recordLeak(reason: String) {
        RewardPenaltyStore().recordZeroRewardPenalty(
            agentId = "cloud-uploader",
            reason = "Deployment stopped: $reason",
            violationClass = "SECRET_LEAK_IN_DEPLOY_ARTIFACT"
        )
    }
}

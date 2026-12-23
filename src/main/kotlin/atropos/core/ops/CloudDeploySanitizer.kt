/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.ops

import atropos.core.autonomy.RewardPenaltyStore
import atropos.core.security.SecretSinkMatrix
import java.nio.file.Files
import java.nio.file.Path

/**
 * SD7-T-022: looks for secrets in exactly the files an upload would publish.
 *
 * Size, depth and file type make no difference: whatever is published is read to its end. One match
 * stops the upload and is recorded as a leak.
 */
object CloudDeploySanitizer {
    private const val PART = 1 shl 20

    /** Longer than any token, so one that lies across two parts is still seen whole. */
    private const val OVERLAP = 4_096

    fun sanitizeBeforeUpload(folder: Path): Boolean {
        val leaking = firstSecretIn(DeployableFiles.of(folder)) ?: return true
        RewardPenaltyStore().recordZeroRewardPenalty(
            agentId = "cloud-uploader",
            reason = "Deployment artifact contains unredacted credentials at $leaking",
            violationClass = "SECRET_LEAK_IN_DEPLOY_ARTIFACT"
        )
        return false
    }

    /** The name of the first file that holds a secret, or null. */
    fun firstSecretIn(files: Map<String, Path>): String? =
        files.entries.firstOrNull { (_, file) -> holdsSecret(file) }?.key

    private fun holdsSecret(file: Path): Boolean {
        Files.newInputStream(file).use { input ->
            var tail = ""
            while (true) {
                val bytes = input.readNBytes(PART)
                if (bytes.isEmpty()) return false
                // One byte, one character: any file can be read this way, and tokens are plain ASCII.
                val text = tail + bytes.toString(Charsets.ISO_8859_1)
                if (SecretSinkMatrix.scrubTokens(text) != text) return true
                tail = text.takeLast(OVERLAP)
            }
        }
    }
}

// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.artifact

import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject

/**
 * The record a jar swap leaves beside the candidate: which bytes replaced which, and the checks the
 * caller supplied. It is a receipt, not a certificate: it claims nothing that was not handed in.
 */
object JarSwapReceipt {
    fun write(
        candidate: Path,
        candidateSha256: String,
        previousSha256: String?,
        evidence: List<JarSwapEvidence>,
        at: Instant
    ): Path {
        val body = JSONObject()
            .put("candidate", candidate.fileName.toString())
            .put("candidateSha256", candidateSha256)
            .put("previousSha256", previousSha256 ?: JSONObject.NULL)
            .put("at", at.toString())
            .put(
                "evidence",
                JSONArray(evidence.map { JSONObject().put("kind", it.kind).put("passed", it.passed).put("detail", it.detail) })
            )
        return Files.writeString(candidate.resolveSibling("${candidate.fileName}.receipt.json"), body.toString(2) + "\n")
    }
}

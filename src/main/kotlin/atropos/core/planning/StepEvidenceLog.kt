/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.planning

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.security.MessageDigest

/**
 * What each step really did, one appended line per outcome.
 *
 * This is the only record a completion gate may read as evidence for a step. A folder that merely
 * exists says nothing about the step being judged; a line written when the step ran does, and the
 * hashes in it can be compared with the files as they are now.
 */
class StepEvidenceLog(private val root: Path) {
    private val directory = root.resolve(".atropos/planning/evidence")

    fun append(nodeId: String, evidence: ExecutionEvidence): Path {
        Files.createDirectories(directory)
        val hashes = evidence.relatedPaths.mapNotNull { path -> hashOf(path)?.let { "$path=$it" } }
        val line = listOf(
            "timestamp=${evidence.recordedAt}",
            "kind=${flat(evidence.kind)}",
            "detail=${flat(evidence.detail)}",
            "paths=${evidence.relatedPaths.joinToString("|") { flat(it) }}",
            "sha256=${hashes.joinToString("|") { flat(it) }}"
        ).joinToString("\t") + "\n"
        val file = fileOf(nodeId)
        Files.writeString(file, line, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND)
        return file
    }

    /** Why the last record of [nodeId] is not evidence of a finished step, or null when it is. */
    fun problem(nodeId: String): String? {
        val file = fileOf(nodeId)
        if (!Files.isRegularFile(file)) return "no record that this step ran"
        val lines = runCatching { Files.readAllLines(file, StandardCharsets.UTF_8) }
            .getOrElse { return "the record of this step is unreadable" }
        val last = lines.lastOrNull { it.isNotBlank() } ?: return "the record of this step is empty"
        val fields = last.split('\t').associate { it.substringBefore('=') to it.substringAfter('=', "") }
        val kind = fields["kind"].orEmpty()
        if (kind.isBlank()) return "the record of this step is unreadable"
        if (kind == FAILURE) return "the step's last record is a failure: ${fields["detail"].orEmpty().take(200)}"
        val changed = fields["sha256"].orEmpty().split('|').filter { it.isNotBlank() }.filter { entry ->
            hashOf(entry.substringBeforeLast('=')) != entry.substringAfterLast('=')
        }
        return if (changed.isEmpty()) null
        else "files changed after the step was recorded: ${changed.joinToString(", ") { it.substringBeforeLast('=') }}"
    }

    private fun fileOf(nodeId: String): Path {
        val file = directory.resolve("$nodeId.log").normalize()
        require(file.startsWith(directory.normalize())) { "step id escapes the evidence folder: $nodeId" }
        return file
    }

    private fun hashOf(path: String): String? = runCatching {
        val file = root.resolve(path).normalize()
        if (!Files.isRegularFile(file)) return null
        MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)).joinToString("") { "%02x".format(it) }
    }.getOrNull()

    private fun flat(text: String): String = text.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ')

    companion object {
        const val COMPLETION = "completion"
        const val FAILURE = "failure"
    }
}

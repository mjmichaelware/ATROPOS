/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.bridge.projection

import atropos.bridge.http.JsonWriter
import atropos.core.artifact.ArtifactHasher
import atropos.core.policy.BoundedProcessRunner
import atropos.core.security.RedactionFilter
import atropos.data.cache.CodebaseDeltaTreeTracker
import atropos.data.cache.FileDelta
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant

/** The files that differ from the last commit, and nothing else: path, kind of change, hash, byte delta and time. */
class DeltaRegisterProjection(
    private val repoRoot: Path,
    private val changes: () -> List<FileDelta> = { CodebaseDeltaTreeTracker(repoRoot.toString()).getActiveWorkspaceDeltas() },
    private val runner: BoundedProcessRunner = BoundedProcessRunner(),
    private val redactionFilter: RedactionFilter = RedactionFilter()
) {
    fun render(): String = JsonWriter.obj(
        "ok" to JsonWriter.bool(true),
        "entries" to JsonWriter.arr(changes().take(LIMIT).map(::entry))
    )

    private fun entry(change: FileDelta): String {
        val file = repoRoot.resolve(change.relativePath).normalize().takeIf { it.startsWith(repoRoot) && Files.isRegularFile(it) }
        val now = file?.let { runCatching { Files.size(it) }.getOrNull() }
        val changed = file?.let { runCatching { Files.getLastModifiedTime(it).toInstant() }.getOrNull() }
        return JsonWriter.obj(
            "id" to JsonWriter.str(change.relativePath),
            "path" to JsonWriter.str(redactionFilter.redact(change.relativePath)),
            "kind" to JsonWriter.str(kind(change.status)),
            "sha256" to JsonWriter.nullable(file?.let { runCatching { ArtifactHasher.sha256Bytes(Files.readAllBytes(it)) }.getOrNull() }),
            "bytes" to JsonWriter.num((now ?: 0L) - committedSize(change)),
            // A deleted file has no time of its own any more.
            "createdAt" to JsonWriter.nullable(changed?.let(Instant::toString))
        )
    }

    private fun kind(status: String): String = when {
        status == "??" || 'A' in status -> "added"
        'D' in status -> "deleted"
        'R' in status -> "renamed"
        else -> "modified"
    }

    private fun committedSize(change: FileDelta): Long {
        if (change.status == "??" || 'A' in change.status) return 0L
        val size = runner.run(
            listOf("git", "cat-file", "-s", "HEAD:${change.relativePath}"), repoRoot,
            timeoutMillis = 2_000, maxOutputBytes = 4_096, maxOutputLines = 4, narrate = false
        )
        return size.stdout.trim().toLongOrNull() ?: 0L
    }

    private companion object {
        const val LIMIT = 100
    }
}

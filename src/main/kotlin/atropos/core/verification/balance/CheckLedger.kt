// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.balance

import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.time.Instant

/** One recorded run of a check against a commit. */
data class CheckRun(val checkId: String, val commit: String, val passed: Boolean, val at: Instant)

/**
 * SD12-AF-07. Append-only record of check outcomes per commit, so a claim can show that its checks
 * were red before the work and green at it. Each line is synced before [record] returns; a line cut
 * short by a crash is skipped on read instead of poisoning the history.
 */
class CheckLedger(private val file: Path) {

    fun record(outcome: CheckRun) {
        require(outcome.checkId.isNotBlank() && outcome.checkId.none { it.isWhitespace() }) { "check id must be one word: '${outcome.checkId}'" }
        require(COMMIT.matches(outcome.commit)) { "commit must be a hex object id: '${outcome.commit}'" }
        Files.createDirectories(file.toAbsolutePath().parent)
        val line = "${outcome.checkId}\t${outcome.commit}\t${if (outcome.passed) "PASS" else "FAIL"}\t${outcome.at.toEpochMilli()}\n"
        FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.APPEND).use { channel ->
            channel.write(java.nio.ByteBuffer.wrap(line.toByteArray(StandardCharsets.UTF_8)))
            channel.force(true)
        }
    }

    fun outcomes(checkId: String): List<CheckRun> = all().filter { it.checkId == checkId }

    fun all(): List<CheckRun> {
        if (!Files.isRegularFile(file)) return emptyList()
        val text = String(Files.readAllBytes(file), StandardCharsets.UTF_8)
        // Only newline-terminated lines are complete records.
        return text.split('\n').dropLast(1).mapNotNull(::parse)
    }

    private fun parse(line: String): CheckRun? {
        val parts = line.split('\t')
        if (parts.size != 4 || !COMMIT.matches(parts[1])) return null
        val passed = when (parts[2]) { "PASS" -> true; "FAIL" -> false; else -> return null }
        val millis = parts[3].toLongOrNull() ?: return null
        return CheckRun(parts[0], parts[1], passed, Instant.ofEpochMilli(millis))
    }

    companion object {
        private val COMMIT = Regex("[0-9a-f]{7,64}")
        fun at(repoRoot: Path): CheckLedger = CheckLedger(repoRoot.resolve(".atropos/verification/check-history.tsv"))
    }
}

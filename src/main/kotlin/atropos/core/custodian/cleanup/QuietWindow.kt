// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.custodian.cleanup

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * SD12-AF-06. Clean-up happens while nobody is working, the way sleep clears waste: a window of
 * local hours, [startHour] inclusive to [endHour] exclusive, that may wrap past midnight.
 */
data class QuietWindow(val startHour: Int, val endHour: Int, val zone: ZoneId = ZoneId.systemDefault()) {
    init {
        require(startHour in 0..23 && endHour in 0..24 && startHour != endHour) { "quiet window $startHour-$endHour is empty or out of range" }
    }

    fun contains(now: Instant): Boolean {
        val hour = ZonedDateTime.ofInstant(now, zone).hour
        return if (startHour < endHour) hour in startHour until endHour else hour >= startHour || hour < endHour
    }

    /** One id per occurrence of the window, so a window runs its clean-up at most once. */
    fun occurrenceId(now: Instant): String {
        val local = ZonedDateTime.ofInstant(now, zone)
        val opened = if (startHour > endHour && local.hour < endHour) local.minusDays(1) else local
        return "${opened.toLocalDate()}T%02d-%02d".format(startHour, endHour)
    }

    companion object {
        val NIGHTLY = QuietWindow(2, 5)
        /** Manual runs: the operator asked, so the window is now. */
        val ANY_TIME = QuietWindow(0, 24)
    }
}

/** Durable record of window occurrences already cleaned, one id per line, appended and synced. */
class CleanupWindowLog(private val file: Path) {
    fun hasRun(occurrence: String): Boolean =
        Files.isRegularFile(file) && Files.readAllLines(file, StandardCharsets.UTF_8).any { it.substringBefore('\t') == occurrence }

    fun record(occurrence: String, summary: String) {
        Files.createDirectories(file.parent)
        Files.write(file, "$occurrence\t${summary.replace('\n', ' ').replace('\t', ' ')}\n".toByteArray(StandardCharsets.UTF_8),
            StandardOpenOption.CREATE, StandardOpenOption.APPEND, StandardOpenOption.SYNC)
    }
}

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.util

import java.time.LocalTime
import java.time.ZonedDateTime

/**
 * The five fields of a cron expression: minute, hour, day of the month, month, day of the week
 * (0 or 7 is Sunday). Each is `*`, a number, a range, a list of those, and may end in a step.
 * As in cron itself, a day counts when either of the two day fields names it, if both name any.
 */
class CronExpression private constructor(
    private val minutes: List<Int>,
    private val hours: List<Int>,
    private val days: Set<Int>?,
    private val months: List<Int>,
    private val weekdays: Set<Int>?
) {
    /** The first time after [moment], in the time zone of [moment]. */
    fun next(moment: ZonedDateTime): ZonedDateTime {
        var date = moment.toLocalDate()
        repeat(MAX_DAYS) {
            val byDay = days?.contains(date.dayOfMonth)
            val byWeekday = weekdays?.contains(date.dayOfWeek.value % 7)
            val named = if (byDay == null || byWeekday == null) byDay ?: byWeekday ?: true else byDay || byWeekday
            if (named && date.monthValue in months) {
                for (hour in hours) for (minute in minutes) {
                    val time = date.atTime(LocalTime.of(hour, minute)).atZone(moment.zone)
                    if (time.isAfter(moment)) return time
                }
            }
            date = date.plusDays(1)
        }
        error("no such day exists")
    }

    companion object {
        /** Long enough to reach the 29th of February from anywhere. */
        private const val MAX_DAYS = 366 * 9
        private val PART = Regex("""(\*|(\d+)(?:-(\d+))?)(?:/(\d+))?""")

        /** Throws an [IllegalArgumentException] that says which part cannot be read. */
        fun parse(text: String): CronExpression {
            val fields = text.trim().split(Regex("\\s+"))
            require(fields.size == 5) { "a cron expression has five fields, not ${fields.size}: '$text'" }
            return CronExpression(
                minutes = field(fields[0], 0..59),
                hours = field(fields[1], 0..23),
                days = field(fields[2], 1..31).toSet().takeIf { fields[2] != "*" },
                months = field(fields[3], 1..12),
                weekdays = field(fields[4], 0..7).map { it % 7 }.toSet().takeIf { fields[4] != "*" }
            ).also { it.next(ZonedDateTime.now()) }
        }

        private fun field(text: String, allowed: IntRange): List<Int> = text.split(',').flatMap { part ->
            val match = requireNotNull(PART.matchEntire(part)) { "'$part' is no part of a cron expression" }
            val (all, from, to, step) = match.destructured
            val first = if (all == "*") allowed.first else from.toInt()
            val last = when {
                all == "*" -> allowed.last
                to.isNotEmpty() -> to.toInt()
                step.isNotEmpty() -> allowed.last
                else -> first
            }
            val every = if (step.isEmpty()) 1 else step.toInt()
            require(first in allowed && last in allowed && first <= last && every > 0) { "'$part' is outside $allowed" }
            (first..last step every).toList()
        }.distinct().sorted()
    }
}

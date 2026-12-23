/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.factory

import atropos.core.util.CronExpression
import atropos.core.verification.charter.Charter
import java.time.ZonedDateTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

@Charter(
    id = "CH-cron-01",
    guards = ["SD12-AF-02"],
    statement = "If a task is given a cron expression, then it runs at the times that expression names, again and again, and at no other time.",
    hit = "A task for every fifth minute waits for that minute, runs, and waits for the next one.",
    miss = "The task runs at once, or only once, or an expression that means nothing is accepted.",
    reviewBy = "2027-06-23"
)
class ScheduledTaskSchedulerTest {
    /** A Wednesday. */
    private val start = ZonedDateTime.parse("2026-12-23T10:03:20Z")

    private fun next(cron: String, from: ZonedDateTime = start) = CronExpression.parse(cron).next(from).toLocalDateTime().toString()

    @Test
    fun the_next_time_is_the_one_the_expression_names() {
        mapOf(
            "* * * * *" to "2026-12-23T10:04",
            "*/5 * * * *" to "2026-12-23T10:05",
            "3 10 * * *" to "2026-12-24T10:03",
            "0 0,12-14 * * *" to "2026-12-23T12:00",
            "30 8 1 * *" to "2027-01-01T08:30",
            "0 9 * * 1-5" to "2026-12-24T09:00",
            "0 9 * * 7" to "2026-12-27T09:00",
            "0 9 31 * 0" to "2026-12-27T09:00",
            "0 0 29 2 *" to "2028-02-29T00:00"
        ).forEach { (cron, time) -> assertEquals(time, next(cron), cron) }
        assertEquals("2026-12-23T10:05", next("*/5 * * * *", start.withMinute(4).withSecond(59)))
    }

    @Test
    fun an_expression_that_means_nothing_is_refused() {
        listOf("", "soon", "* * * *", "60 * * * *", "* 5-3 * * *", "*/0 * * * *", "* * 0 * *", "0 0 31 2 *", "a * * * *").forEach { cron ->
            assertFailsWith<RuntimeException>(cron) { ScheduledTaskScheduler().scheduleTask(cron) { } }
        }
    }

    @Test
    fun a_task_waits_for_its_time_and_comes_back() {
        val shortBefore = start.withMinute(4).withSecond(59).withNano(980_000_000)
        val soon = ScheduledTaskScheduler { shortBefore }
        val twice = CountDownLatch(2)
        soon.scheduleTask("*/5 * * * *") {
            twice.countDown()
            error("a failed run is not the last one")
        }
        assertTrue(twice.await(10, TimeUnit.SECONDS))
        assertEquals(listOf("*/5 * * * *"), soon.getScheduledCrons())
        soon.shutdown()

        val runs = AtomicInteger()
        val later = ScheduledTaskScheduler { start }
        later.scheduleTask("*/5 * * * *") { runs.incrementAndGet() }
        later.scheduleBackgroundTask("after everything that is due", 50) { }.get(10, TimeUnit.SECONDS)
        assertEquals(0, runs.get(), "ran a hundred seconds early")
        later.shutdown()
    }
}

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.factory

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-cron-01",
    guards = ["SD12-AF-02"],
    statement = "If a task is given a cron expression, then it runs at the times that expression names, again and again, and at no other time.",
    hit = "A task for every fifth minute waits for that minute, runs, and waits for the next one.",
    miss = "The task runs at once, or only once, or an expression that means nothing is accepted.",
    reviewBy = "2027-06-23"
)
class ScheduledTaskSchedulerTest

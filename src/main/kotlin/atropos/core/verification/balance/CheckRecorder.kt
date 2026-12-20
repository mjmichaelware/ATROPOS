// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.balance

import atropos.core.policy.BoundedProcessRunner
import java.nio.file.Path
import java.time.Instant

/**
 * SD12-AF-07. Writes each check run to the [CheckLedger] against the commit it ran on, so that
 * a later claim can show its checks were red before the work. Recording never blocks a gate: a
 * tree with no commit (or an unwritable ledger) simply records nothing.
 */
class CheckRecorder(
    private val repoRoot: Path,
    private val ledger: CheckLedger = CheckLedger.at(repoRoot),
    private val runner: BoundedProcessRunner = BoundedProcessRunner(),
    private val clock: () -> Instant = { Instant.now() }
) {
    /** Records [results] (check name to passed) at HEAD; returns how many were written. */
    fun record(results: List<Pair<String, Boolean>>): Int {
        val head = runner.run(listOf("git", "rev-parse", "HEAD"), repoRoot).takeIf { it.exitCode == 0 }?.stdout?.trim()
            ?: return 0
        val at = clock()
        return results.count { (name, passed) ->
            runCatching { ledger.record(CheckRun(idOf(name), head, passed, at)) }.isSuccess
        }
    }

    companion object {
        /** Check names become one-word ids: whitespace runs turn into '-'. */
        fun idOf(name: String): String = name.trim().replace(Regex("""\s+"""), "-")
    }
}

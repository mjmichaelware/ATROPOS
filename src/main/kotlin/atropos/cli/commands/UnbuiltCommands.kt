/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.cli.commands

/** Commands the menus offer that have nothing behind them yet. They say so instead of reporting success. */
object UnbuiltCommands {
    private val missing = mapOf(
        "/architect" to "no second model checks a plan",
        "/compact" to "ATROPOS keeps no conversation that could be shortened",
        "/batch" to "nothing schedules parallel work from here",
        "/simplify" to "nothing rewrites code for you from here",
        "/rewind" to "the whole project can't be set back; '/agent worktree rollback <id>' undoes one isolated copy",
        "/session fork" to "a session can't be split in two",
        "/session clear" to "ATROPOS keeps no conversation that could be cleared"
    )

    val names: Set<String> get() = missing.keys

    fun answer(command: String): String =
        "$command isn't built yet: ${missing.getValue(command)}. Nothing was changed."
}

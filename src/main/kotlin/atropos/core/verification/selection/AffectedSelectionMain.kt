// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.selection

import atropos.core.verification.tree.VerificationTree
import java.nio.file.Paths
import kotlin.system.exitProcess

/**
 * SD12-TT-10 entry point for CI: `./gradlew -q affectedSelection --args="<base> <head>"`.
 * Prints `key=value` lines for $GITHUB_OUTPUT. CI uses this engine selection; it has no
 * selector of its own.
 */
fun main(args: Array<String>) {
    val root = Paths.get("").toAbsolutePath()
    val head = args.getOrNull(1) ?: git(root.toFile(), "rev-parse", "HEAD").trim()
    val base = args.getOrNull(0)?.takeIf { it.isNotBlank() && !it.all { c -> c == '0' } } ?: git(root.toFile(), "rev-parse", "$head~1").trim()
    val tree = VerificationTree.load(root) ?: run { System.err.println("purpose tree missing"); exitProcess(2) }
    val changed = git(root.toFile(), "diff", "--name-only", base, head).lines().filter { it.isNotBlank() }
    val selection = AffectedSelection(root, tree)
    val s = selection.select(changed, head)
    fun filters(tests: List<String>) = tests.joinToString(" ") { "--tests '${selection.filterFor(it)}'" }
    println("filters=${filters(s.tests)}")
    println("count=${s.tests.size}")
    println("sentinel_filters=${filters(s.sentinels)}")
    println("sentinel_count=${s.sentinels.size}")
    println("escalation_filters=${filters(s.escalation)}")
    println("owners=${s.owners.sorted().joinToString(",")}")
    println("ancestors=${s.ancestors.sorted().joinToString(",")}")
    println("babysitters=${s.babysitters.sorted().joinToString(",")}")
    println("skipped_uncharted=${s.skippedUncharted}")
}

private fun git(dir: java.io.File, vararg args: String): String {
    val p = ProcessBuilder(listOf("git") + args).directory(dir).redirectErrorStream(true).start()
    val out = p.inputStream.bufferedReader().readText()
    check(p.waitFor() == 0) { "git ${args.joinToString(" ")} failed: $out" }
    return out
}

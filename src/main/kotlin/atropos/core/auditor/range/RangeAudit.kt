// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.auditor.range

import java.nio.file.Path

/** What the engine found in a range, and which gate modules it can judge. */
data class RangeAuditReport(val base: String, val head: String, val findings: List<RangeFinding>, val covered: List<String>) {
    val errors: List<RangeFinding> get() = findings.filter { it.error }

    /** The comparison format shared with scripts/ci/anti_fake/agreement.py. */
    fun keysText(): String = buildString {
        covered.sorted().forEach { appendLine("module $it") }
        errors.map { it.key }.toSortedSet().forEach { appendLine("error $it") }
    }
}

/**
 * SD12-AF-08. The anti-faking rules run inside the engine over a commit range: the same rules
 * ATROPOS applies to code it writes for anyone. CI runs this beside its Python copy and compares
 * the errors; the Python copy retires only after both cover the same modules and agree on 20
 * consecutive runs.
 */
class RangeAudit(private val checks: List<RangeCheck> = DEFAULT) {

    fun run(repoRoot: Path, base: String, head: String): RangeAuditReport {
        val diff = RangeDiff(repoRoot, base, head)
        require(diff.git("rev-parse", "--verify", "--quiet", "$base^{commit}") != null) { "base $base is not a commit" }
        require(diff.git("rev-parse", "--verify", "--quiet", "$head^{commit}") != null) { "head $head is not a commit" }
        return RangeAuditReport(base, head, checks.flatMap { it.check(diff) }, checks.map { it.gateModule })
    }

    companion object {
        val DEFAULT: List<RangeCheck> = listOf(LocLimitsCheck, PlaceholderCheck, CommentOnlyAtomCheck, TestFrameworkCheck, LedgerClaimCheck)

        /** `audit --range <base>..<head> [--keys]`: prints findings (or comparison keys); exit code 1 on any error. */
        fun cli(args: List<String>, repoRoot: Path = Path.of(".")): Int {
            val range = args.dropWhile { it != "--range" }.drop(1).firstOrNull()
            val parts = range?.split("..")
            if (parts == null || parts.size != 2 || parts.any { it.isBlank() }) {
                System.err.println("usage: atropos audit --range <base>..<head> [--keys]")
                return 2
            }
            val report = RangeAudit().run(repoRoot, parts[0], parts[1])
            if ("--keys" in args) print(report.keysText())
            else {
                report.findings.forEach { println("${if (it.error) "ERROR" else "warn "} ${it.title} ${it.path}: ${it.message}") }
                println("engine audit: ${report.errors.size} error(s) over ${report.covered.size} rule module(s)")
            }
            return if (report.errors.isEmpty()) 0 else 1
        }
    }
}

/** Entry for CI (gradle task `rangeAudit`), so the comparison never boots providers or config. */
fun main(args: Array<String>) {
    kotlin.system.exitProcess(RangeAudit.cli(args.toList()))
}

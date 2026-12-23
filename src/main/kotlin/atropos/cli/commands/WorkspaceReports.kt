/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.cli.commands

import atropos.ast.AstSymbolGraph
import atropos.ast.AstSymbolKind
import atropos.core.AtroposRepoRootLocator
import atropos.core.policy.AgencyDisposition
import atropos.core.policy.BoundedAgencyGate
import atropos.core.policy.BoundedProcessResult
import atropos.core.policy.BoundedProcessRunner
import atropos.core.policy.ExecutionPolicyEngine
import atropos.core.policy.ShellActionProposals
import atropos.core.verification.ArchitectureComplianceChecker
import java.nio.file.Path

/** Answers /map, /lint and /system grep from the project's own files. Reads only. */
class WorkspaceReports(
    private val root: Path = AtroposRepoRootLocator.resolve(),
    private val processes: BoundedProcessRunner = BoundedProcessRunner(),
    private val gate: BoundedAgencyGate = BoundedAgencyGate(ExecutionPolicyEngine(root))
) {
    /** Kotlin packages and how many names each declares; with [filter], the names in matching files. */
    fun map(filter: String = ""): List<String> {
        val symbols = AstSymbolGraph(root).build()
            .filter { it.kind != AstSymbolKind.FILE && path(it.file).contains(filter, ignoreCase = true) }
        if (symbols.isEmpty()) {
            return listOf(if (filter.isBlank()) "No Kotlin source found under $root." else "No Kotlin file matches '$filter'.")
        }
        val rows = if (filter.isBlank()) {
            symbols.groupBy { it.packageName.ifBlank { "(no package)" } }.entries
                .sortedByDescending { it.value.size }
                .map { (name, declared) -> "$name  ${declared.map { it.file }.distinct().size} files, ${declared.size} names" }
        } else {
            symbols.map { "${path(it.file)}:${it.line}  ${it.kind.name.lowercase()} ${it.name}" }
        }
        return listOf("${symbols.map { it.file }.distinct().size} files, ${symbols.size} names") + shortened(rows)
    }

    /** Checks the files git tracks against the architecture rules. */
    fun lint(): List<String> {
        val listed = git("ls-files")
        if (listed.exitCode != 0) return listOf("lint could not list the project's files: ${reason(listed)}")
        val files = listed.stdout.lineSequence().filter { it.isNotBlank() }.map { root.resolve(it).toFile() }.toList()
        val report = ArchitectureComplianceChecker().checkFiles(files)
        val summary = "${report.scannedFiles} source files checked against the architecture rules: ${report.violations.size} problems"
        return listOf(summary) + shortened(report.violations.map { it.render().replace("$root/", "") })
    }

    fun grep(pattern: String): List<String> {
        if (pattern.isBlank()) return listOf("usage: /system grep <pattern>")
        val found = git("grep", "-n", "-I", "-E", "-e", pattern)
        return when (found.exitCode) {
            0 -> shortened(found.stdout.lines().filter { it.isNotBlank() })
            1 -> listOf("No tracked file contains '$pattern'.")
            else -> listOf("search failed: ${reason(found)}")
        }
    }

    private fun git(vararg arguments: String): BoundedProcessResult {
        val command = listOf("git") + arguments
        val decision = gate.evaluate(ShellActionProposals.forCommand(command, root))
        if (decision.disposition != AgencyDisposition.ALLOWED) {
            return BoundedProcessResult(null, false, 0L, "", "", false, launchError = decision.reason)
        }
        return processes.run(command, root, 60_000L, 4_194_304, 100_000)
    }

    private fun reason(result: BoundedProcessResult): String =
        result.launchError ?: result.stderr.lineSequence().firstOrNull { it.isNotBlank() } ?: "git gave no reason"

    private fun path(file: Path): String = root.relativize(file).toString().replace('\\', '/')

    private fun shortened(rows: List<String>): List<String> =
        if (rows.size <= MAX_ROWS) rows else rows.take(MAX_ROWS) + "... and ${rows.size - MAX_ROWS} more"

    private companion object {
        const val MAX_ROWS = 40
    }
}

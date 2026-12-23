/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.neurosymbolic

import atropos.core.policy.BoundedProcessRunner
import java.nio.file.Files
import java.nio.file.Path

data class TlcExecutionConfig(
    val workerCount: Int = 4,
    val timeoutMillis: Long = 120_000L,
    /** Path to `tla2tools.jar`. Null means TLC is not installed here. */
    val toolsJar: Path? = System.getenv(TOOLS_ENV)?.takeIf { it.isNotBlank() }?.let { Path.of(it) }
) {
    companion object {
        const val TOOLS_ENV = "ATROPOS_TLA2TOOLS"
    }
}

/** [ran] separates "TLC checked it" from "nothing checked it". [passed] requires [ran]. */
data class TlcReport(
    val ran: Boolean,
    val passed: Boolean,
    val distinctStates: Long,
    val statesGenerated: Long,
    val detail: String
)

/**
 * SD7-T-141: headless TLC harness. Runs the real model checker on a specification and reports what
 * it printed. Without `tla2tools.jar` (see [TlcExecutionConfig.TOOLS_ENV]) the report says so.
 *
 * Every definition named `TypeOK` or ending in `Safety` is checked as an invariant and every one
 * ending in `Liveness` as a temporal property. At least one of each is required.
 */
class TlcModelCheckerHarness(
    private val config: TlcExecutionConfig = TlcExecutionConfig(),
    private val runner: BoundedProcessRunner = BoundedProcessRunner()
) {
    fun check(spec: String): Boolean = execute(spec).passed

    fun checkSpec(spec: TlaAlloySpec): TlcReport = execute(spec.tlaSpec)

    fun execute(spec: String): TlcReport {
        val module = MODULE.find(spec)?.groupValues?.get(1) ?: return notRun("not a TLA+ module")
        val names = DEFINITION.findAll(spec).map { it.groupValues[1] }.filterNot { it.startsWith("Action_") }.toList()
        val invariants = names.filter { it == "TypeOK" || it.endsWith("Safety") }
        val properties = names.filter { it.endsWith("Liveness") }
        if ("Spec" !in names || invariants.isEmpty() || properties.isEmpty()) {
            return notRun("the module needs Spec, a safety invariant and a liveness property")
        }
        val jar = config.toolsJar?.takeIf { Files.isRegularFile(it) }
            ?: return notRun("TLC is not installed: set ${TlcExecutionConfig.TOOLS_ENV} to tla2tools.jar")

        val dir = Files.createTempDirectory("atropos-tlc-")
        return try {
            Files.writeString(dir.resolve("$module.tla"), spec)
            Files.writeString(
                dir.resolve("$module.cfg"),
                "SPECIFICATION Spec\nINVARIANTS ${invariants.joinToString(" ")}\nPROPERTIES ${properties.joinToString(" ")}\n"
            )
            val java = Path.of(System.getProperty("java.home"), "bin", "java").toString()
            val result = runner.run(
                command = listOf(
                    java, "-XX:+UseParallelGC", "-cp", jar.toAbsolutePath().toString(), "tlc2.TLC",
                    "-workers", config.workerCount.coerceIn(1, 16).toString(), "-config", "$module.cfg", "$module.tla"
                ),
                directory = dir,
                timeoutMillis = config.timeoutMillis,
                maxOutputBytes = 1024 * 1024,
                maxOutputLines = 10_000
            )
            when {
                result.launchError != null -> notRun("TLC did not start: ${result.launchError}")
                result.timedOut -> notRun("TLC did not finish within ${config.timeoutMillis}ms")
                else -> readReport(result.exitCode, result.stdout)
            }
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    /** A pass needs exit 0, TLC's own completion line and a state count. */
    internal fun readReport(exitCode: Int?, stdout: String): TlcReport {
        val counts = COUNTS.findAll(stdout).lastOrNull()?.groupValues
        val generated = counts?.get(1)?.replace(",", "")?.toLongOrNull() ?: 0L
        val distinct = counts?.get(2)?.replace(",", "")?.toLongOrNull() ?: 0L
        val error = stdout.lineSequence().firstOrNull { it.startsWith("Error:") }
        val passed = exitCode == 0 && error == null && COMPLETED in stdout && distinct > 0
        val detail = error ?: if (passed) COMPLETED else "TLC exited $exitCode without completing: ${stdout.takeLast(200).trim()}"
        return TlcReport(ran = true, passed = passed, distinctStates = distinct, statesGenerated = generated, detail = detail)
    }

    private fun notRun(reason: String) =
        TlcReport(ran = false, passed = false, distinctStates = 0L, statesGenerated = 0L, detail = reason)

    private companion object {
        const val COMPLETED = "Model checking completed. No error has been found."
        val MODULE = Regex("""-{4,}\s*MODULE\s+(\w+)\s*-{4,}""")
        val DEFINITION = Regex("""(?m)^(\w+)\s*==""")
        val COUNTS = Regex("""([\d,]+) states generated, ([\d,]+) distinct states found""")
    }
}

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.neurosymbolic

import atropos.core.factory.ProjectStart
import atropos.core.policy.BoundedProcessResult
import atropos.core.policy.BoundedProcessRunner
import atropos.core.policy.SecretEnvironment
import java.nio.file.Path
import java.util.Random

/** @param timeLimitMillis ends the run early; the report says how many transactions there really were. */
data class ChaosWorkloadConfig(
    val transactionCount: Int = 10_000,
    val seed: Long = 42L,
    val timeLimitMillis: Long = 30_000L,
    val answerLimitMillis: Long = 5_000L
)

/** One kind of input that a program did not survive, and what it said. */
data class ChaosFailure(val input: String, val what: String)

/** @param notDriven why there is nothing to report. A program that was never started has proven nothing. */
data class ChaosReport(val transactionsRun: Int, val failed: Int, val failures: List<ChaosFailure>, val notDriven: String? = null) {
    val passed: Boolean get() = notDriven == null && transactionsRun > 0 && failed == 0

    val errorRate: Double get() = if (transactionsRun == 0) 1.0 else failed.toDouble() / transactionsRun

    fun render(): String = when {
        notDriven != null -> "not tried with hostile input: $notDriven"
        passed -> "started $transactionsRun times with hostile input, broke off never"
        else -> "started $transactionsRun times with hostile input, broke off $failed times: " +
            failures.joinToString("; ") { "on ${it.input} (${it.what})" }
    }
}

/**
 * SD7-T-150: starts a program again and again with input nobody would call friendly. The same seed
 * gives the same input. What a right answer would be is for the project's own tests; here a program
 * fails when it breaks off with an error it did not handle, or does not come to an end.
 */
class ChaosWorkloadDriver(
    private val config: ChaosWorkloadConfig = ChaosWorkloadConfig(),
    private val runner: BoundedProcessRunner = BoundedProcessRunner()
) {
    fun drive(target: String): Boolean = execute(Path.of(target)).passed

    fun execute(project: Path, seed: Long = config.seed): ChaosReport {
        val command = ProjectStart.command(project) ?: return notDriven("how to start it is not known")
        val calm = start(command, project, ByteArray(0))
        calm.launchError?.let { return notDriven(it) }
        if (calm.timedOut) return notDriven("it does not end by itself, so it is no program that answers and stops")
        val began = System.nanoTime()
        val failures = linkedMapOf<String, String>()
        var run = 0
        var failed = 0
        while (run < config.transactionCount && (System.nanoTime() - began) / 1_000_000 < config.timeLimitMillis) {
            val kind = Kind.entries[run % Kind.entries.size]
            val broken = brokenOff(start(command, project, kind.make(Random(seed + run))))
            if (broken != null) {
                failed++
                failures.putIfAbsent(kind.said, broken)
            }
            run++
        }
        return ChaosReport(run, failed, failures.map { ChaosFailure(it.key, it.value) })
    }

    private fun start(command: List<String>, project: Path, input: ByteArray): BoundedProcessResult = runner.run(
        command = command, directory = project, timeoutMillis = config.answerLimitMillis,
        maxOutputBytes = MAX_BYTES, maxOutputLines = MAX_LINES,
        removeEnvironmentKeys = SecretEnvironment.keys(), standardInput = input, narrate = false
    )

    private fun brokenOff(result: BoundedProcessResult): String? {
        val code = result.exitCode ?: return "no end within ${config.answerLimitMillis} ms"
        if (code == 0) return null
        val said = result.stderr.trim().lines().filter(String::isNotBlank)
        return when {
            UNHANDLED.containsMatchIn(result.stderr) -> said.lastOrNull { ERROR.containsMatchIn(it) } ?: said.last()
            code in SIGNALS -> "ended by signal ${code - 128}"
            else -> null
        }?.take(MAX_SAID)
    }

    private fun notDriven(reason: String) = ChaosReport(0, 0, emptyList(), reason)

    private enum class Kind(val said: String, val make: (Random) -> ByteArray) {
        NOTHING("no input at all", { ByteArray(0) }),
        OPEN_LINE("a line without an end", { r -> text(r, 1 + r.nextInt(80), LETTERS).toByteArray() }),
        EMPTY_LINES("nothing but empty lines", { r -> "\n".repeat(1 + r.nextInt(500)).toByteArray() }),
        LONG_LINE("one very long line", { r -> text(r, 100_000 + r.nextInt(100_000), LETTERS).toByteArray() }),
        MANY_LINES("thousands of lines", { r -> List(5_000) { text(r, r.nextInt(12), LETTERS) }.joinToString("\n").toByteArray() }),
        OTHER_SCRIPTS("other scripts and emoji", { r -> text(r, 1 + r.nextInt(400), SCRIPTS).toByteArray() }),
        CONTROL("control characters", { r -> ByteArray(1 + r.nextInt(400)) { r.nextInt(32).toByte() } }),
        NO_TEXT("bytes that are not text", { r -> ByteArray(1 + r.nextInt(400)).also(r::nextBytes) + 0xFF.toByte() })
    }

    private companion object {
        const val MAX_BYTES = 64 * 1024
        const val MAX_LINES = 1_000
        const val MAX_SAID = 200
        val SIGNALS = 129..159
        val LETTERS = ('a'..'z').map(Char::toString) + listOf(" ", "  ", "\t", ",", "\"", "0", "-1")
        val SCRIPTS = listOf("é", "ß", "中", "文", "ع", "ש", "\u0301", "\u200F", "\u2028", "😀", "👩‍👩‍👧", " ")

        /** What Python, Node, Java, Go and Rust print about an error that nobody caught. */
        val UNHANDLED = Regex("""(?m)^(Traceback \(most recent call last\)|Node\.js v\d|Exception in thread |panic: |thread '.*' .*panicked at)""")
        val ERROR = Regex("""\w*(Error|Exception|panic)\w*\b""")

        fun text(random: Random, length: Int, from: List<String>): String =
            buildString { repeat(length) { append(from[random.nextInt(from.size)]) } }
    }
}

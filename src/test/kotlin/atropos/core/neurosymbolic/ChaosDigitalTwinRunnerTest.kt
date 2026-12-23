/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.neurosymbolic

import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-chaos-twin-01",
    guards = ["SD12-AF-02"],
    statement = "If a finished program is reported to stand up to hostile input, then that program was started with such input and did not break off.",
    hit = "A program that breaks off is reported with the input it broke off on, and one that could not be started is not reported as sound.",
    miss = "Random numbers are counted without starting the program, and every program passes.",
    reviewBy = "2027-06-23"
)
class ChaosDigitalTwinRunnerTest {
    private val project: Path = Files.createTempDirectory("chaos-")

    private fun report(program: String?, answerLimit: Long = 10_000L): ChaosReport {
        if (program != null) Files.writeString(project.resolve("main.py"), program)
        return ChaosDigitalTwinRunner(ChaosWorkloadDriver(ChaosWorkloadConfig(transactionCount = 16, answerLimitMillis = answerLimit)))
            .runChaosSimulation(project)
    }

    @Test
    fun `a program that takes everything passes, and its project is left alone`() {
        val found = report("import sys\nopen('left-behind.txt', 'w').write('x')\nprint(len(sys.stdin.buffer.read()))\n")
        assertTrue(found.passed, found.render())
        assertEquals(16, found.transactionsRun)
        assertFalse(Files.exists(project.resolve("left-behind.txt")))
    }

    @Test
    fun `a program that breaks off is reported with what broke it`() {
        val found = report("import sys\nprint(len(sys.stdin.buffer.read().decode('utf-8')))\n")
        assertFalse(found.passed)
        assertEquals(listOf("bytes that are not text"), found.failures.map { it.input })
        assertContains(found.failures.single().what, "UnicodeDecodeError")
        assertEquals(2, found.failed)
        assertContains(found.render(), "broke off 2 times")
    }

    @Test
    fun `an error the program handles itself is no failure`() {
        assertTrue(report("import sys\nsys.stdin.buffer.read()\nprint('usage: main.py FILE', file=sys.stderr)\nsys.exit(2)\n").passed)
    }

    @Test
    fun `what was never tried has not passed`() {
        val unknown = report(null)
        assertFalse(unknown.passed)
        assertContains(unknown.render(), "not tried with hostile input")
        val endless = report("import time\ntime.sleep(60)\n", answerLimit = 300L)
        assertFalse(endless.passed)
        assertEquals(0, endless.transactionsRun)
    }
}

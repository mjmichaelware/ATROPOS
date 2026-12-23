/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.agent

import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@Charter(
    id = "CH-self-host-sources-01",
    guards = ["SD12-TT-07"],
    statement = "If a self-build replaces its marker in ATROPOS's own source, then nothing that other code uses is lost.",
    hit = "The files in the source are, character for character, what the step would write for the goal they name.",
    miss = "The marker file holds something the step does not write, so the first self-build deletes it and no longer compiles.",
    reviewBy = "2027-06-23"
)
class SelfHostCradleSourcesTest {
    private val goal = SelfHostCradleRuntimeState.LAST_SELF_HOST_GOAL
    private val phase = SelfHostCradleRuntimeState.LAST_SELF_HOST_PHASE

    @Test
    fun the_files_in_the_source_hold_exactly_what_the_step_writes() {
        assertEquals(SelfHostCradleSources.marker(goal, phase), inSource(SelfHostCradleSources.MARKER_PATH))
        assertEquals(SelfHostCradleSources.test(goal, phase), inSource(SelfHostCradleSources.TEST_PATH))
    }

    @Test
    fun a_goal_cannot_break_out_of_its_text() {
        val source = SelfHostCradleSources.marker("goal\"-1", "phase\n11\$x")

        assertTrue(source.contains("LAST_SELF_HOST_GOAL: String = \"goal\\\"-1\""), source)
        assertTrue(source.contains("LAST_SELF_HOST_PHASE: String = \"phase\\n11\\\$x\""), source)
    }

    private fun inSource(path: String): String = Files.readString(Path.of("").toAbsolutePath().resolve(path)).trimEnd()
}

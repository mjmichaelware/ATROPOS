/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.orchestration

import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@Charter(
    id = "CH-orphan-wiring-01",
    guards = ["SD12-AF-03", "SD12-AF-02"],
    statement = "If a subsystem is called wired, then code outside it really calls it.",
    hit = "The doctor says wired as soon as another file calls the subsystem, and not wired when only a comment names it.",
    miss = "The doctor calls a subsystem wired because it could be called, although nothing does.",
    reviewBy = "2027-06-23"
)
class SystemicOrphanDoctorTest {
    private val root: Path = Files.createTempDirectory("orphans-")
    private val doctor = SystemicOrphanDoctor(root)

    private fun source(name: String, text: String) {
        val file = root.resolve("src/main/kotlin/$name")
        Files.createDirectories(file.parent)
        Files.writeString(file, text)
    }

    @Test
    fun what_nothing_calls_is_not_wired() {
        assertFailsWith<IllegalArgumentException> { doctor.wireAll() }
        source("AutonomousWaveOrchestrator.kt", "class AutonomousWaveOrchestrator { fun handleStageFailure() = 1 }")
        source("LivePreviewService.kt", "class LivePreviewService { fun captureStaticHtml() = evidence.captureStaticHtml() }")
        source("Talk.kt", "// handleStageFailure and captureStaticHtml\nval talk = \"handleStageFailure captureStaticHtml\"")
        assertEquals(WiredSubsystems(sentryWired = false, previewWired = false), doctor.wireAll())

        source("a/Run.kt", "fun run(o: AutonomousWaveOrchestrator) { o.handleStageFailure() }")
        assertEquals(WiredSubsystems(sentryWired = true, previewWired = false), doctor.wireAll())
        source("a/Show.kt", "fun show(p: LivePreviewService) = p.captureStaticHtml()")
        assertEquals(WiredSubsystems(sentryWired = true, previewWired = true), doctor.wireAll())
    }
}

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.orchestration

import atropos.core.doctor.KotlinCodeWords
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.name

data class WiredSubsystems(
    val sentryWired: Boolean,
    val previewWired: Boolean
)

/**
 * ATOM-ORP-007: says whether Sentry repair and the UI preview are used by the engine, or only
 * exist. Read from the source, because that something can be called does not mean that it is.
 */
class SystemicOrphanDoctor(
    private val repoRoot: Path
) {
    fun wireAll(): WiredSubsystems {
        val source = repoRoot.resolve("src/main/kotlin")
        require(Files.isDirectory(source)) { "$repoRoot holds no source of the engine, so its wiring cannot be judged" }
        val used = Files.walk(source).use { files ->
            files.filter { it.extension == "kt" }.toList().map { it.name to KotlinCodeWords.of(Files.readString(it)).used }
        }
        fun calledOutside(function: String, owners: Set<String>) = used.any { (file, words) -> file !in owners && function in words }
        return WiredSubsystems(
            sentryWired = calledOutside("handleStageFailure", setOf("AutonomousWaveOrchestrator.kt")),
            previewWired = calledOutside("captureStaticHtml", PREVIEW)
        )
    }

    private companion object {
        /** The preview itself: these hand the call on to each other. */
        val PREVIEW = setOf("LivePreviewService.kt", "LivePreviewEvidenceService.kt", "BrowserActuator.kt")
    }
}

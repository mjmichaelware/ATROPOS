/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.repair

import atropos.core.dopamine.ProviderDopamineRewardTracker
import atropos.core.factory.ProjectLanguage
import atropos.core.provider.ProviderCascadeResult
import atropos.core.provider.ProviderCascadeRouter
import atropos.core.synthesis.PreParserInterceptor
import atropos.core.thinking.Thinking
import java.nio.file.Path

data class DiagnosticSlice(
    val filePath: String,
    val line: Int,
    val column: Int,
    val errorCode: String,
    val message: String,
    val codeExcerpt: String
)

data class HealingAttemptResult(
    val attemptNumber: Int,
    val repairedDiff: String?,
    val diagnosticResolved: Boolean,
    val remainingErrors: List<DiagnosticSlice>,
    val providerUsed: String = "local"
)

class AutonomousAstHealingLoop(
    val repoRoot: Path,
    val maxAttempts: Int = 3,
    private val dopamineTracker: ProviderDopamineRewardTracker = ProviderDopamineRewardTracker.SHARED
) {
    fun sliceCompilerLog(rawLog: String): List<DiagnosticSlice> {
        val slices = mutableListOf<DiagnosticSlice>()
        val regex = Regex("""e: file:///(.+?):(\d+):(\d+)\s+(.+)""")
        for (line in rawLog.lines()) {
            val match = regex.find(line)
            if (match != null) {
                val (file, lineNum, colNum, msg) = match.destructured
                slices.add(
                    DiagnosticSlice(
                        filePath = file,
                        line = lineNum.toIntOrNull() ?: 1,
                        column = colNum.toIntOrNull() ?: 1,
                        errorCode = "KOTLIN_COMPILE_ERR",
                        message = msg,
                        codeExcerpt = ""
                    )
                )
            }
        }
        return slices
    }

    /**
     * Has the failing code written again until [check] no longer finds the error, at most
     * [maxAttempts] times. Every further try is told what is still wrong. An unusable answer counts
     * as a try and never ends the run; an error is only healed when the check says so.
     */
    fun healWithGracefulFailover(
        slice: DiagnosticSlice,
        currentCode: String,
        language: ProjectLanguage,
        cascadeRouter: ProviderCascadeRouter,
        initialProvider: String = "default",
        check: (String) -> List<DiagnosticSlice>
    ): HealingAttemptResult {
        var provider = initialProvider
        var code = currentCode
        var errors = listOf(slice)
        repeat(maxAttempts) { index ->
            val attempt = index + 1
            Thinking.step("repair", "compile repair, try $attempt of $maxAttempts, by $provider")
            val candidate = runCatching { ask(errors, code, language, cascadeRouter, provider, attempt) }
                .onFailure { Thinking.step("repair", "try $attempt gave nothing usable: ${it.message}") }
                .getOrNull() ?: return@repeat
            provider = candidate.providerName
            code = candidate.response
            errors = check(code)
            if (errors.isEmpty()) return HealingAttemptResult(attempt, code, true, emptyList(), provider)
        }
        Thinking.step("repair", "not healed after $maxAttempts tries: ${errors.joinToString("; ") { it.message }}")
        return HealingAttemptResult(maxAttempts, code.takeIf { it != currentCode }, false, errors, provider)
    }

    private fun ask(
        errors: List<DiagnosticSlice>, code: String, language: ProjectLanguage,
        cascadeRouter: ProviderCascadeRouter, provider: String, attempt: Int
    ): ProviderCascadeResult? {
        val said = errors.joinToString("\n") { "${it.filePath}:${it.line}: ${it.message}" }
        return cascadeRouter.completeWithCascade(
            requestedProvider = provider,
            prompt = "[AST HEALING ATTEMPT $attempt]\nThe compiler says:\n$said\nCode:\n$code",
            context = errors.first().message,
            acceptResponse = { candidate ->
                candidate.isNotBlank() && runCatching { PreParserInterceptor.validate(candidate, language, provider, dopamineTracker) }.isSuccess
            }
        ).takeIf { it.response.isNotBlank() && !it.queued }
    }
}

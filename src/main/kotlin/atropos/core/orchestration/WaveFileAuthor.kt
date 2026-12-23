/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.orchestration

import atropos.core.factory.AppFileHelper
import atropos.core.factory.ProjectLanguage
import atropos.core.factory.ProjectLanguageLayout
import atropos.core.provider.AdversarialResponseNormalizer
import atropos.core.synthesis.PayloadLanguageMismatchException
import atropos.core.synthesis.PreParserInterceptor
import atropos.core.util.CodeFenceExtractor
import java.nio.file.Files
import java.nio.file.Path

/**
 * Puts one file in place, in the words of whoever wrote it. There is no built-in source to fall
 * back on: without an author the step fails and the file does not exist.
 */
class WaveFileAuthor(private val model: WaveModel) {
    private val normalizer = AdversarialResponseNormalizer()
    private val testFiles = TestFileCheck()

    fun write(path: String, purpose: String, stepId: String, worktree: Path, request: WaveExecutionRequest): SynthesisResult {
        val root = worktree.toAbsolutePath().normalize()
        val target = root.resolve(path).normalize()
        if (target == root || !target.startsWith(root)) return SynthesisResult(false, "$path is outside the project")

        val language = ProjectLanguage.layoutFor(ProjectLanguage.detect(request.projectSpec.prompt))
        val brief = WaveFileBrief.compose(path, purpose, root, request)
        var problem = ""
        var last: String? = null
        repeat(TRIES) { attempt ->
            val shown = last?.takeIf { it.length <= MAX_SHOWN_CHARS }?.let { "\n=== Your last answer ===\n${it.trimEnd()}\n" }.orEmpty()
            val sentBack = if (problem.isEmpty()) "" else "$shown\nYour last answer could not be used: $problem\nAnswer again in full.\n"
            val answer = when (val asked = model.ask(brief + sentBack, "Writing $path for step $stepId")) {
                is WaveAnswer.Unavailable -> return SynthesisResult(false, "$path was not written: ${asked.reason}")
                is WaveAnswer.Text -> asked
            }
            val source = CodeFenceExtractor.wholeFile(answer.text)
            last = source
            problem = if (source == null) "${answer.author} sent no complete file" else wrongLanguage(answer, language)
            if (source != null && problem.isEmpty()) {
                problem = normalizer.validateSyntax(path, source).violations
                    .ifEmpty { testFiles.faults(root, path, source) }.joinToString("; ")
                // What still looks wrong the last time is written all the same: the project's own check has the last word.
                if (problem.isEmpty() || attempt == TRIES - 1) {
                    target.parent?.let { Files.createDirectories(it) }
                    AppFileHelper.writeAtomic(target, withLineage(source, path, language, request))
                    val doubt = if (problem.isEmpty()) "" else ", although: $problem"
                    return SynthesisResult(true, "$path written by ${answer.author}, ${source.length} characters$doubt")
                }
            }
        }
        return SynthesisResult(false, "$path was not written: $problem")
    }

    private fun wrongLanguage(answer: WaveAnswer.Text, language: ProjectLanguage): String = try {
        PreParserInterceptor.validate(answer.text, language, answer.author)
        ""
    } catch (mismatch: PayloadLanguageMismatchException) {
        mismatch.message
    }

    /** Names the request a source file came from, once. The author's own text follows unchanged. */
    private fun withLineage(answer: String, path: String, language: ProjectLanguage, request: WaveExecutionRequest): String {
        if (path.substringAfterLast('.', "") !in SOURCE_EXTENSIONS) return answer
        val comment = ProjectLanguageLayout.forLanguage(language).commentPrefix
        val mark = "$comment ATROPOS lineage: prompt_sha256=${request.lineage.promptSha256}\n"
        // Whoever was shown the file as it was may have copied the mark along.
        val source = answer.replace(mark, "")
        if (!source.startsWith("#!")) return mark + source
        val firstLine = source.substringBefore('\n') + "\n"
        return firstLine + mark + source.substringAfter('\n', "")
    }

    private companion object {
        const val TRIES = 3

        /** A longer answer is not shown again: the question would no longer fit a small model. */
        const val MAX_SHOWN_CHARS = 8_000

        /** Files that can carry a comment on their first line. A manifest such as package.json cannot. */
        val SOURCE_EXTENSIONS = setOf("py", "ts", "tsx", "js", "mjs", "go", "rs", "java", "kt", "kts")
    }
}

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.orchestration

import atropos.core.factory.AppFileHelper
import atropos.core.factory.ProjectLanguage
import atropos.core.factory.ProjectLanguageLayout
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
    fun write(path: String, purpose: String, stepId: String, worktree: Path, request: WaveExecutionRequest): SynthesisResult {
        val root = worktree.toAbsolutePath().normalize()
        val target = root.resolve(path).normalize()
        if (target == root || !target.startsWith(root)) return SynthesisResult(false, "$path is outside the project")

        val answer = when (val asked = model.ask(WaveFileBrief.compose(path, purpose, root, request), "Writing $path for step $stepId")) {
            is WaveAnswer.Unavailable -> return SynthesisResult(false, "$path was not written: ${asked.reason}")
            is WaveAnswer.Text -> asked
        }
        val language = ProjectLanguage.layoutFor(ProjectLanguage.detect(request.projectSpec.prompt))
        val source = CodeFenceExtractor.wholeFile(answer.text)
            ?: return SynthesisResult(false, "$path was not written: ${answer.author} sent no complete file")
        try {
            PreParserInterceptor.validate(answer.text, language, answer.author)
        } catch (mismatch: PayloadLanguageMismatchException) {
            return SynthesisResult(false, "$path was not written: ${mismatch.message}")
        }
        target.parent?.let { Files.createDirectories(it) }
        AppFileHelper.writeAtomic(target, withLineage(source, path, language, request))
        return SynthesisResult(true, "$path written by ${answer.author}, ${source.length} characters")
    }

    /** Names the request a source file came from. The author's own text follows unchanged. */
    private fun withLineage(source: String, path: String, language: ProjectLanguage, request: WaveExecutionRequest): String {
        if (path.substringAfterLast('.', "") !in SOURCE_EXTENSIONS) return source
        val comment = ProjectLanguageLayout.forLanguage(language).commentPrefix
        val mark = "$comment ATROPOS lineage: prompt_sha256=${request.lineage.promptSha256}\n"
        if (!source.startsWith("#!")) return mark + source
        val firstLine = source.substringBefore('\n') + "\n"
        return firstLine + mark + source.substringAfter('\n', "")
    }

    private companion object {
        /** Files that can carry a comment on their first line. A manifest such as package.json cannot. */
        val SOURCE_EXTENSIONS = setOf("py", "ts", "tsx", "js", "mjs", "go", "rs", "java", "kt", "kts")
    }
}

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.orchestration

import atropos.core.factory.AppProjectGenerator
import atropos.core.factory.GeneratedTree
import atropos.core.factory.ProjectLanguage
import atropos.core.factory.ProjectLanguageLayout
import atropos.core.security.RedactionFilter
import java.nio.file.Files
import java.nio.file.Path

/** The whole of what an author is told before writing one file: the request, the files so far, and the check. */
object WaveFileBrief {
    /** Room for the files already there. The request itself is never shortened. */
    private const val MAX_CONTEXT_CHARS = 40_000

    fun compose(path: String, purpose: String, worktree: Path, request: WaveExecutionRequest): String {
        val intent = request.projectSpec.intent
        val language = ProjectLanguage.layoutFor(ProjectLanguage.detect(request.projectSpec.prompt))
        val packageName = AppProjectGenerator.safeName(intent.name)
        return buildString {
            appendLine("Write one file of a program. It has to work, not only look finished.")
            appendLine("file: $path")
            appendLine("purpose: $purpose")
            appendLine("language: ${language.displayName}")
            appendLine("name: ${intent.name} (package or module name where one is needed: $packageName)")
            appendLine("kind: ${intent.kind}")
            if (intent.features.isNotEmpty()) appendLine("features: ${intent.features.joinToString(", ")}")
            section("What was asked for", RedactionFilter().redact(request.prompt))
            existing(path, worktree)
            section(
                "How the finished project is checked (verify.sh)",
                ProjectLanguageLayout.forLanguage(language).foundation(packageName).getValue("verify.sh")
            )
            appendLine()
            appendLine("Rules:")
            appendLine("- Do everything the request asks of this file. No placeholders, no stubs, no pretended results.")
            appendLine("- Use only the standard library unless a manifest above names a package.")
            appendLine("- A test must fail when the program does not do what was asked.")
            appendLine("- Answer with the contents of $path and nothing else.")
        }
    }

    private fun StringBuilder.existing(path: String, worktree: Path) {
        val nearestFirst = GeneratedTree.files(worktree).filter { it != "verify.sh" }
            .sortedWith(compareByDescending<String> { it.commonPrefixWith(path).length }.thenBy { it })
        var room = MAX_CONTEXT_CHARS
        var leftOut = 0
        for (file in nearestFirst) {
            val text = runCatching { Files.readString(worktree.resolve(file)) }.getOrNull()
            if (text == null || text.length > room) {
                leftOut++
                continue
            }
            room -= text.length
            section(if (file == path) "$file as it is now" else file, text)
        }
        if (leftOut > 0) appendLine("($leftOut more files are not shown.)")
    }

    private fun StringBuilder.section(title: String, body: String) {
        appendLine()
        appendLine("=== $title ===")
        appendLine(body.trimEnd())
    }
}

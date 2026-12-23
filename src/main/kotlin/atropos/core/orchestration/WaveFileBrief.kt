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

    /** Smaller models put strings into sys.stdin or open files that nobody wrote. This way needs neither. */
    private val PYTHON_RUN = """
        |- When the program reads its input and prints its answer, run it like this:
        |    result = subprocess.run([sys.executable, "main.py"], input="the input", capture_output=True, text=True)
        |    self.assertEqual(result.stdout, "what it has to print")
    """.trimMargin()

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
            asked(path, request)
            existing(path, worktree)
            section(
                "How the finished project is checked (verify.sh)",
                ProjectLanguageLayout.forLanguage(language).foundation(packageName).getValue("verify.sh")
            )
            appendLine()
            appendLine("Rules:")
            appendLine("- Do everything the request asks of this file. No placeholders, no stubs, no pretended results.")
            appendLine("- Import or define every name the file uses, also what it uses from the other files.")
            appendLine("- Use only the standard library unless a manifest above names a package.")
            if (RepairBrief.isTest(path)) {
                appendLine("- A test must fail when the program does not do what was asked. It imports or runs the program and never holds a copy of it.")
                testForm(language)?.let { appendLine("- $it") }
                if (language == ProjectLanguage.PYTHON) appendLine(PYTHON_RUN)
                appendLine("- Let the test work out what has to be counted or calculated, for example len(text). A number counted in the head is often wrong.")
            }
            appendLine("- Answer with the contents of $path and nothing else.")
        }
    }

    /**
     * A planned file gets its own passages and the names of its neighbours. The whole request comes
     * with it as long as it is short; a long document would bury the few lines that matter here.
     */
    private fun StringBuilder.asked(path: String, request: WaveExecutionRequest) {
        val redaction = RedactionFilter()
        val plan = WaveFilePlan.load(request.targetDirectory)
        val planned = plan?.files?.firstOrNull { it.path == path }
        if (planned == null || request.prompt.length <= WaveFilePlanner.PART_CHARS) {
            section("What was asked for", redaction.redact(request.prompt))
        }
        if (planned == null) return
        val passages = RequestPassages.of(request.prompt).filter { it.number in planned.passages }
        section("The passages this file answers", passages.joinToString("\n") { redaction.redact(it.toString()) })
        section("The other files of the program", plan.files.filter { it != planned }.joinToString("\n") { "${it.path}: ${it.purpose}" })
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

    /** What the check above takes for a test. Anything else is passed over without a word. */
    private fun testForm(language: ProjectLanguage): String? = when (language) {
        ProjectLanguage.PYTHON -> "Tests are methods named test_... in a class based on unittest.TestCase. Plain functions are never run."
        ProjectLanguage.TYPESCRIPT -> "Tests are calls of test(...) from 'node:test'."
        ProjectLanguage.GO -> "Tests are functions named Test... that take a *testing.T."
        ProjectLanguage.RUST -> "Tests are functions marked with #[test]."
        ProjectLanguage.KOTLIN, ProjectLanguage.JAVA -> "The tests are run by the main function of this file, which must throw when one of them fails."
        else -> null
    }

    private fun StringBuilder.section(title: String, body: String) {
        appendLine()
        appendLine("=== $title ===")
        appendLine(body.trimEnd())
    }
}

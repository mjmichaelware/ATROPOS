/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.benchmark

import atropos.core.worktree.IsolatedWorktreeService
import atropos.core.worktree.WorktreePatchPaths
import java.nio.file.Files
import java.nio.file.Path

enum class ReproducerStatus {
    CONFIRMED_FAILURE,
    FALSE_POSITIVE_PASSED,
    SYNTAX_CRASH,
    TIMEOUT,
    NOT_RUN
}

data class ReproducerResult(
    val reproducerScriptPath: String,
    val status: ReproducerStatus,
    val baselineExitCode: Int?,
    val failureOutput: String,
    val executionDurationMs: Long
)

data class PatchCheck(val fixed: Boolean, val detail: String)

/**
 * Writes a Python script that shows an issue. The script prints [ReproducingTestSynthesizer.MARKER]
 * and exits with 1 while the issue is there, and exits with 0 once it is gone. Null means no answer.
 */
fun interface ReproducerAuthor {
    fun write(issueId: String, issueText: String, candidateFiles: List<String>): String?
}

/** Runs a command in a directory and returns its exit code and output. */
fun interface ReproducerRunner {
    fun run(command: List<String>, directory: Path): Pair<Int, String>
}

/**
 * Shows that an issue is real before a patch, and gone after it.
 *
 * Reading the issue and writing the script takes a model, so that is a slot. With no author or no
 * runner connected the answer is that nothing ran, never that the issue was reproduced or fixed.
 */
class ReproducingTestSynthesizer(
    val repoRoot: Path,
    private val author: ReproducerAuthor? = null,
    private val runner: ReproducerRunner? = null,
    private val worktrees: IsolatedWorktreeService = IsolatedWorktreeService(repoRoot)
) {
    fun synthesizeMinimalReproducer(issueId: String, issueText: String, candidateFiles: List<String>): String? =
        author?.write(issueId, issueText, candidateFiles)?.takeIf { it.isNotBlank() }

    /** Runs the script on the project's committed code, in a copy. */
    fun executeBaselineValidation(scriptContent: String): ReproducerResult {
        val copy = worktrees.createWorktree("reproduce", listOf(SCRIPT)).record
            ?: return ReproducerResult(SCRIPT, ReproducerStatus.NOT_RUN, null, "no isolated copy to run in", 0)
        return try {
            Files.writeString(copy.worktreePath.resolve(SCRIPT), scriptContent)
            runIn(copy.worktreePath)
        } finally {
            worktrees.removeWorktree(copy.id)
        }
    }

    /** The script must fail on the code without the patch and pass with it, in the same copy. */
    fun verifyPatchEliminatesBug(scriptContent: String, patchDiff: String): PatchCheck {
        val touched = WorktreePatchPaths.extract(patchDiff)
        if (touched.isEmpty()) return PatchCheck(false, "the patch changes no file")
        if (SCRIPT in touched) return PatchCheck(false, "the patch changes the script that judges it")
        val copy = worktrees.createWorktree("verify-patch", touched + SCRIPT).record
            ?: return PatchCheck(false, "no isolated copy to run in")
        return try {
            Files.writeString(copy.worktreePath.resolve(SCRIPT), scriptContent)
            val before = runIn(copy.worktreePath)
            if (before.status != ReproducerStatus.CONFIRMED_FAILURE) {
                return PatchCheck(false, "the issue was not reproduced without the patch: ${before.status}")
            }
            if (!worktrees.applyPatch(copy.id, patchDiff)) return PatchCheck(false, "the patch does not apply")
            val after = runIn(copy.worktreePath)
            when (after.status) {
                ReproducerStatus.FALSE_POSITIVE_PASSED -> PatchCheck(true, "failed without the patch and passed with it")
                else -> PatchCheck(false, "with the patch the script still ends as ${after.status}: ${after.failureOutput.take(200)}")
            }
        } finally {
            worktrees.removeWorktree(copy.id)
        }
    }

    private fun runIn(directory: Path): ReproducerResult {
        val run = runner ?: return ReproducerResult(SCRIPT, ReproducerStatus.NOT_RUN, null, "no runner is connected", 0)
        val start = System.nanoTime()
        // -B: a compiled copy of the unpatched module, left by the first run, could hide the patch.
        val answer = runCatching { run.run(listOf("python3", "-B", SCRIPT), directory) }
        val duration = (System.nanoTime() - start) / 1_000_000
        val (exitCode, output) = answer.getOrElse {
            return ReproducerResult(SCRIPT, ReproducerStatus.NOT_RUN, null, "the runner stopped: ${it.message}", duration)
        }
        val status = when {
            exitCode == 0 -> ReproducerStatus.FALSE_POSITIVE_PASSED
            exitCode == 124 -> ReproducerStatus.TIMEOUT
            // Python also exits with 1 when the script itself is broken; only the marker tells them apart.
            exitCode == 1 && MARKER in output -> ReproducerStatus.CONFIRMED_FAILURE
            else -> ReproducerStatus.SYNTAX_CRASH
        }
        return ReproducerResult(SCRIPT, status, exitCode, output, duration)
    }

    companion object {
        const val SCRIPT = "reproduce_issue.py"
        const val MARKER = "REPRODUCED_FAIL"
    }
}

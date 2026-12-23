/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.factory

import atropos.core.orchestration.RepairDialogue
import atropos.core.orchestration.WaveExecutionRequest
import atropos.core.orchestration.WaveExecutionResult
import atropos.core.worktree.GitWorktreeOperation
import java.nio.file.Files
import java.nio.file.Path

/**
 * The last step of a factory run: check the finished project as a whole, commit it to a repository
 * of its own, and write down what is there. Any refusal ends the run; none is noted and passed over.
 */
class FactoryDelivery(
    private val verification: AppVerificationHelper,
    private val git: AppGitHelper = AppGitHelper()
) {
    fun deliver(request: WaveExecutionRequest, result: WaveExecutionResult): GeneratedAppProject {
        check(result.success) { "nothing to deliver: ${result.message}" }
        val project = request.targetDirectory
        val proof = verification.runVerify(project)
        val hashes = GeneratedTree.hashes(project)
        check(hashes.isNotEmpty()) { "nothing to deliver: $project holds no files" }
        val tree = AppFileHelper.treeDigest(hashes)
        val branch = AppProjectGenerator.branchName(request.projectSpec, request.requestId)
        val commit = commit(project, branch, request.requestId)
        val evidence = project.resolve(".atropos/evidence/app-manifest.txt")
        Files.createDirectories(evidence.parent)
        AppFileHelper.writeAtomic(evidence, manifest(request, result, branch, commit, tree, hashes, proof))
        return GeneratedAppProject(
            path = project.toString(),
            spec = request.projectSpec,
            files = hashes.keys.toList(),
            evidencePath = evidence.toString(),
            commitId = commit,
            branch = branch,
            treeSha256 = tree,
            exportPath = project.toString(),
            planningDagId = result.dagId,
            plannedAtomIds = result.completedAtoms
        )
    }

    private fun commit(project: Path, branch: String, requestId: String): String {
        if (!Files.exists(project.resolve(".git"))) git.runGit(project, GitWorktreeOperation.INIT)
        // An empty answer means git refused: without this the commands below would reach the repository around the project.
        check(Files.exists(project.resolve(".git"))) { "the project could not be given a git repository" }
        // The branch is there already when the same request is run again.
        if (git.runGit(project, GitWorktreeOperation.REV_PARSE_BRANCH).trim() != branch) {
            git.runGit(project, GitWorktreeOperation.CHECKOUT_BRANCH, branch)
        }
        git.runGit(project, GitWorktreeOperation.ADD_ALL)
        git.runGit(project, GitWorktreeOperation.COMMIT, "Verified output of $requestId")
        val head = git.runGit(project, GitWorktreeOperation.REV_PARSE_HEAD).trim()
        val left = git.runGit(project, GitWorktreeOperation.STATUS_PORCELAIN).trim()
        check(head.matches(Regex("[0-9a-f]{40,64}")) && left.isEmpty()) { "the verified project could not be committed" }
        return head
    }

    private fun manifest(
        request: WaveExecutionRequest, result: WaveExecutionResult, branch: String, commit: String,
        tree: String, hashes: Map<String, String>, proof: String
    ): String = buildString {
        appendLine("request_id=${request.requestId}")
        appendLine("prompt_sha256=${request.lineage.promptSha256}")
        appendLine("completed_atoms=${result.completedAtoms.joinToString(",")}")
        appendLine("branch=$branch")
        appendLine("commit=$commit")
        appendLine("tree_sha256=$tree")
        appendLine("verification_exit=0")
        proof.lines().filter { it.startsWith("verification_output_") }.forEach { appendLine(it) }
        val rulings = request.targetDirectory.resolve(RepairDialogue.RULINGS)
        if (Files.isRegularFile(rulings)) Files.readAllLines(rulings).forEach { appendLine("disputed_test=$it") }
        // Said outright, because the project's own tests are not a second pair of eyes.
        appendLine("independent_audit=not_run")
        hashes.forEach { (path, hash) -> appendLine("file.$path=$hash") }
    }
}

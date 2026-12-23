/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.benchmark

import atropos.core.github.GitHubActionsCheckDispatcher
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import org.json.JSONObject

data class BenchmarkMatrixJob(
    val batchId: String,
    val instanceSlice: List<String>,
    val providerConfig: String,
    val maxConcurrency: Int
)

data class BenchmarkRunProgress(
    val totalTasks: Int,
    val completed: Int,
    val passed: Int,
    val failed: Int,
    val passRate: Double
)

/** What a finished batch measured, and the hash of the result files it was read from. */
data class BenchmarkReceipt(val batchId: String, val progress: BenchmarkRunProgress, val resultsSha256: String)

/**
 * Starts a benchmark batch on GitHub and reads back what it measured.
 *
 * The run leaves one JSON file per instance, `{"resolved": true|false}` named after the instance,
 * in the batch's `results` folder. Only those files count: an instance without one is not finished,
 * and nothing is estimated.
 */
class RemoteBenchmarkOrchestrator(
    private val ghaDispatcher: GitHubActionsCheckDispatcher,
    private val repoRoot: Path
) {
    /** Records the batch once GitHub accepted it. Throws, leaving no record, when it did not. */
    fun triggerRemoteBatch(owner: String, repo: String, matrix: BenchmarkMatrixJob) {
        require(matrix.instanceSlice.isNotEmpty()) { "a batch needs at least one instance" }
        (matrix.instanceSlice + matrix.batchId).forEach { require(NAME.matches(it)) { "not a usable name: $it" } }
        val payload = JSONObject()
            .put("batch_id", matrix.batchId)
            .put("instances", matrix.instanceSlice)
            .put("provider_config", matrix.providerConfig)
            .put("max_concurrency", matrix.maxConcurrency)
        ghaDispatcher.sendRepositoryDispatch(owner, repo, EVENT, payload)
        val folder = Files.createDirectories(folderOf(matrix.batchId))
        Files.writeString(folder.resolve(BATCH_FILE), payload.toString(2) + "\n")
    }

    fun pollBatchProgress(batchId: String): BenchmarkRunProgress {
        val outcomes = outcomes(batchId)
        val finished = outcomes.values.filterNotNull()
        val passed = finished.count { it }
        return BenchmarkRunProgress(
            totalTasks = outcomes.size,
            completed = finished.size,
            passed = passed,
            failed = finished.size - passed,
            passRate = if (finished.isEmpty()) 0.0 else passed.toDouble() / finished.size
        )
    }

    /** The receipt of a finished batch. Throws, naming what is missing, while any instance is open. */
    fun aggregateEvaluationReceipts(batchId: String): BenchmarkReceipt {
        val outcomes = outcomes(batchId)
        val open = outcomes.filterValues { it == null }.keys
        check(open.isEmpty()) { "batch $batchId is not finished: ${open.size} without a result, first ${open.first()}" }
        val digest = MessageDigest.getInstance("SHA-256")
        outcomes.keys.sorted().forEach { digest.update(Files.readAllBytes(resultOf(batchId, it))) }
        return BenchmarkReceipt(batchId, pollBatchProgress(batchId), digest.digest().joinToString("") { "%02x".format(it) })
    }

    /** Every instance of the batch with its outcome, or null while there is no readable result. */
    private fun outcomes(batchId: String): Map<String, Boolean?> {
        val batch = folderOf(batchId).resolve(BATCH_FILE)
        check(Files.isRegularFile(batch)) { "no batch $batchId was started here" }
        return JSONObject(Files.readString(batch)).getJSONArray("instances").map { it.toString() }.associateWith { instance ->
            runCatching { JSONObject(Files.readString(resultOf(batchId, instance))).opt("resolved") as? Boolean }.getOrNull()
        }
    }

    private fun folderOf(batchId: String): Path {
        require(NAME.matches(batchId)) { "not a usable name: $batchId" }
        return repoRoot.resolve(".atropos/evidence/swe-bench").resolve(batchId)
    }

    private fun resultOf(batchId: String, instance: String): Path = folderOf(batchId).resolve("results/$instance.json")

    private companion object {
        const val EVENT = "swe_bench_matrix_batch"
        const val BATCH_FILE = "batch.json"
        val NAME = Regex("[A-Za-z0-9][A-Za-z0-9_.-]*")
    }
}

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.synthesis

import atropos.core.dag.DagNode
import atropos.core.orchestration.ProviderWaveModel
import atropos.core.orchestration.WaveExecutionRequest
import atropos.core.orchestration.WaveModel
import atropos.core.orchestration.WaveNodeSynthesizer
import java.nio.file.Files
import java.nio.file.Path

data class NodeSynthesisResult(
    val nodeId: String,
    val success: Boolean,
    val message: String,
    val outputFiles: List<String> = emptyList()
)

/**
 * SD7-T-011 / SD7-T-100: carries out one step of a DAG in its worktree. Which provider answers is
 * the business of [model]; the writing, with its limited number of tries, is the business of
 * [WaveNodeSynthesizer]. What this adds: a step is done when the files it promises are there.
 */
class AtomSynthesisWorker(model: WaveModel = ProviderWaveModel()) {
    private val synthesizer = WaveNodeSynthesizer(model)

    fun synthesize(node: DagNode, worktree: Path, request: WaveExecutionRequest): NodeSynthesisResult {
        val made = synthesizer.synthesizeNode(node, worktree, request)
        if (!made.success) return NodeSynthesisResult(node.id, false, made.message)
        val missing = node.expectedOutputs.filterNot { Files.isRegularFile(worktree.resolve(it)) }
        if (missing.isNotEmpty()) return NodeSynthesisResult(node.id, false, "not written: ${missing.joinToString(", ")}")
        return NodeSynthesisResult(node.id, true, made.message, node.expectedOutputs)
    }
}

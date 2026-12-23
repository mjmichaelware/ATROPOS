/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.dag

import java.nio.file.Path

/** Which files a step names, and whether they lie inside the territory it declared. */
class DagStepTerritory(private val repoRoot: Path) {
    fun violation(node: DagNode, candidatePaths: List<String>): String? {
        if (node.territory.isEmpty()) return null
        val paths = candidatePaths.mapNotNull(::resolve).distinct()
        if (paths.isEmpty()) return "territory enforcement could not determine affected paths"
        val roots = node.territory.map { resolve(it) ?: repoRoot.resolve(it).normalize() }
        val outside = paths.filterNot { path -> roots.any(path::startsWith) }
        return if (outside.isEmpty()) null else "territory violation: ${outside.joinToString(", ")}"
    }

    fun resolve(pathText: String): Path? = when {
        pathText.isBlank() -> null
        pathText.startsWith("/") -> Path.of(pathText).normalize()
        else -> repoRoot.resolve(pathText).normalize()
    }

    fun pathsIn(command: String): List<String> =
        PATH.findAll(command).map { it.value.trimEnd('.', ',', ';', ':') }.toList()

    private companion object {
        val PATH = Regex("""(?:/tmp|src|docs|scripts|ops|build|\.atropos|[A-Za-z0-9_.-]+/)[A-Za-z0-9_./-]+""")
    }
}

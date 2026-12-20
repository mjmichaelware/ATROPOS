/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.dloi

import java.nio.file.Path

/**
 * SD12-RP-06. Where DLOI finds the documents it addresses: the lakehouse corpus, never the
 * engine's own specification. `ATROPOS_LAKEHOUSE_DIR` names it; otherwise it lives under the
 * repository's untracked `.atropos/lakehouse/corpus`.
 */
object LakehouseCorpus {
    const val ENV = "ATROPOS_LAKEHOUSE_DIR"
    const val DEFAULT_RELATIVE = ".atropos/lakehouse/corpus"

    fun root(repoRoot: Path, env: Map<String, String> = System.getenv()): Path {
        val configured = env[ENV]?.trim().orEmpty()
        return if (configured.isNotEmpty()) Path.of(configured).toAbsolutePath().normalize()
        else repoRoot.toAbsolutePath().normalize().resolve(DEFAULT_RELATIVE)
    }
}

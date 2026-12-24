/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.specgraph

import atropos.core.AtroposInstallationLocator
import atropos.core.factory.BundledSpecGraph
import java.nio.file.Files
import java.nio.file.Path

/** Where the Foundry is: the folder SPECGRAPH_ROOT names, else beside this installation, else the copy in the jar. */
object FoundryLocation {
    /** Null when there is none. A folder that was named and holds no Foundry is not quietly replaced by another. */
    fun find(named: String? = System.getenv("SPECGRAPH_ROOT")): Path? {
        val chosen = named?.trim().orEmpty()
        if (chosen.isNotEmpty()) return Path.of(chosen).toAbsolutePath().normalize().takeIf(::holdsReader)
        return AtroposInstallationLocator.resource("apps/specgraph-foundry")?.takeIf(::holdsReader)
            ?: BundledSpecGraph.root()?.takeIf(::holdsReader)
    }

    fun holdsReader(root: Path): Boolean = Files.isRegularFile(root.resolve("src/specgraph_foundry/reader/__main__.py"))
}

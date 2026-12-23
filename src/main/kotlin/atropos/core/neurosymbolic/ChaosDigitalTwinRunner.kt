/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.neurosymbolic

import atropos.core.factory.GeneratedTree
import java.nio.file.Files
import java.nio.file.Path

/** Tries hostile input on a copy of a finished project, so that nothing the program does reaches the project. */
class ChaosDigitalTwinRunner(private val workload: ChaosWorkloadDriver = ChaosWorkloadDriver()) {
    fun runChaosSimulation(worktree: Path, seed: Long = 42L): ChaosReport {
        val twin = Files.createTempDirectory("atropos-twin-")
        return try {
            GeneratedTree.all(worktree).forEach { file ->
                Files.createDirectories(twin.resolve(file).parent)
                Files.copy(worktree.resolve(file), twin.resolve(file))
            }
            workload.execute(twin, seed)
        } finally {
            twin.toFile().deleteRecursively()
        }
    }
}

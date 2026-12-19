// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * SD12-TT-07. Immune memory: every real defect ever found is kept as a permanent broken variant,
 * so every future check of the same subject is measured against it. Variants are test fixtures
 * (architecture, not logs) under `src/test/resources/defect-memory/<subject>/<sha>.txt`.
 */
class DefectMemory(private val repoRoot: Path) {
    private val dir: Path get() = repoRoot.resolve(ROOT)

    /** Stores [brokenSource] for [subject]; idempotent, written atomically. Returns the fixture path. */
    fun remember(subject: String, description: String, brokenSource: String): Path {
        val folder = dir.resolve(safe(subject))
        Files.createDirectories(folder)
        val target = folder.resolve(sha256(brokenSource).take(16) + ".txt")
        if (!Files.exists(target)) {
            val temp = Files.createTempFile(folder, "defect", ".tmp")
            Files.writeString(temp, "# $description\n$brokenSource", StandardCharsets.UTF_8)
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE)
        }
        return target
    }

    /** Every remembered broken variant for [subject], usable as extra mutants. */
    fun recall(subject: String): List<Mutant> {
        val folder = dir.resolve(safe(subject))
        if (!Files.isDirectory(folder)) return emptyList()
        Files.list(folder).use { files ->
            return files.filter { it.toString().endsWith(".txt") }.sorted().map { file ->
                val text = Files.readString(file, StandardCharsets.UTF_8)
                Mutant(text.substringBefore('\n').removePrefix("# "), 0, text.substringAfter('\n'))
            }.collect(java.util.stream.Collectors.toList())
        }
    }

    private fun safe(subject: String) = subject.replace(Regex("""[^A-Za-z0-9._-]"""), "_")

    private fun sha256(text: String) = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(StandardCharsets.UTF_8)).joinToString("") { "%02x".format(it) }

    companion object {
        const val ROOT = "src/test/resources/defect-memory"
    }
}

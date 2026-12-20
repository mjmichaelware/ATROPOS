// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.formula

import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardOpenOption

/**
 * SD12-AF-04. Hidden examples for formulas, written by one role and revealed only to an Auditor
 * grading someone else's work: an exam the implementer has not seen. The vault lives outside the
 * repository, so a worker reading the tree cannot copy the answers into its code. Each line is
 * synced on write; a line cut short by a crash is ignored on read.
 */
class HiddenExampleVault(private val dir: Path = defaultDir()) {

    fun seal(formulaId: String, author: String, example: FormulaExample) {
        require(SAFE.matches(formulaId) && author.isNotBlank() && author.none { it == '\t' || it == '\n' }) { "bad vault entry" }
        val inputs = example.inputs.entries.sortedBy { it.key }.joinToString(";") { (k, v) ->
            require(k.none { it == '=' || it == ';' || it == '\t' }) { "input name '$k' cannot be stored" }
            "$k=${v.toBits()}"
        }
        val line = "$author\t$inputs\t${example.expected.toBits()}\t${example.tolerance.toBits()}\n"
        Files.createDirectories(dir)
        FileChannel.open(file(formulaId), StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.APPEND).use {
            it.write(java.nio.ByteBuffer.wrap(line.toByteArray(StandardCharsets.UTF_8)))
            it.force(true)
        }
    }

    /**
     * The examples for [formulaId], for grading [implementer]'s code. Only an auditor may ask, the
     * auditor may not grade its own work, and examples the implementer wrote are withheld (they
     * are not hidden from the person who wrote them).
     */
    fun reveal(formulaId: String, grader: String, implementer: String): List<FormulaExample> {
        require(grader.startsWith(AUDITOR_PREFIX)) { "hidden examples are revealed only to an auditor role, not '$grader'" }
        require(grader != implementer) { "an auditor cannot grade its own work" }
        val f = file(formulaId)
        if (!Files.isRegularFile(f)) return emptyList()
        return String(Files.readAllBytes(f), StandardCharsets.UTF_8).split('\n').dropLast(1).mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.size != 4 || parts[0] == implementer) return@mapNotNull null
            runCatching {
                val inputs = parts[1].split(';').filter { it.isNotEmpty() }.associate { kv ->
                    kv.substringBefore('=') to Double.fromBits(kv.substringAfter('=').toLong())
                }
                FormulaExample(inputs, Double.fromBits(parts[2].toLong()), Double.fromBits(parts[3].toLong()))
            }.getOrNull()
        }
    }

    private fun file(formulaId: String): Path = dir.resolve("$formulaId.tsv")

    companion object {
        const val AUDITOR_PREFIX = "auditor"
        private val SAFE = Regex("[A-Za-z0-9._-]+")
        fun defaultDir(): Path = Paths.get(System.getProperty("user.home"), ".atropos", "auditor", "hidden-examples")
    }
}

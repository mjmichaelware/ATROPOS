/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.factory

import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path

/**
 * Writes files as a tar archive that depends only on their names, contents and executable bit: no
 * times, no users. The same files always give the same bytes.
 */
class TarWriter(private val out: OutputStream) {
    fun file(name: String, source: Path) {
        val size = Files.size(source)
        out.write(header(name, size, if (Files.isExecutable(source)) "0000755" else "0000644"))
        val written = Files.copy(source, out)
        check(written == size) { "$name changed while it was packed" }
        out.write(ByteArray(((BLOCK - size % BLOCK) % BLOCK).toInt()))
    }

    fun end() = out.write(ByteArray(2 * BLOCK))

    private fun header(name: String, size: Long, mode: String): ByteArray {
        val (prefix, short) = split(name)
        val block = ByteArray(BLOCK)
        fun put(offset: Int, text: String) = text.toByteArray().copyInto(block, offset)
        put(0, short)
        put(100, mode)
        put(108, "0000000")
        put(116, "0000000")
        put(124, size.toString(8).padStart(11, '0'))
        put(136, "00000000000")
        put(148, " ".repeat(8))
        put(156, "0")
        put(257, "ustar")
        put(263, "00")
        put(345, prefix)
        val sum = block.sumOf { it.toInt() and 0xff }
        put(148, sum.toString(8).padStart(6, '0'))
        block[154] = 0
        block[155] = ' '.code.toByte()
        return block
    }

    /** The format holds 100 bytes of name and 155 of folders before it. */
    private fun split(name: String): Pair<String, String> {
        if (name.toByteArray().size <= 100) return "" to name
        val cut = name.indices.firstOrNull {
            name[it] == '/' && name.substring(it + 1).toByteArray().size <= 100 && name.substring(0, it).toByteArray().size <= 155
        }
        requireNotNull(cut) { "the path is too long for a tar archive: $name" }
        return name.substring(0, cut) to name.substring(cut + 1)
    }

    private companion object {
        const val BLOCK = 512
    }
}

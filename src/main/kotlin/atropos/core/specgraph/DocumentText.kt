/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.specgraph

import atropos.core.ingest.AttachmentReader
import atropos.core.ingest.MentionResolution
import java.nio.file.Files
import java.nio.file.Path

/** The words of a document, whole or not at all. PDF and Word files are opened, anything else has to be text. */
object DocumentText {
    private const val LONGEST = 20_000_000
    private val CONTAINERS = setOf("pdf", "docx")

    fun of(file: Path): String {
        if (!Files.isRegularFile(file)) throw DocumentNotRead("there is no file $file")
        val kind = file.fileName.toString().substringAfterLast('.', "").lowercase().takeIf { it in CONTAINERS } ?: "txt"
        val read = AttachmentReader(maxPromptChars = LONGEST).read(MentionResolution.Resolved(file, kind))
            ?: throw DocumentNotRead("$file could not be opened")
        if (read.truncated) throw DocumentNotRead("$file is too long to be read whole")
        val text = read.text
        if (text.isNullOrBlank() || '\u0000' in text) throw DocumentNotRead("no words could be taken out of $file")
        return text
    }
}

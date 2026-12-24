/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.specgraph

import atropos.core.factory.AppFileHelper
import atropos.core.thinking.Narrate
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest

/**
 * Understands what a text asks for, and holds what was made against it. Both need a model; without
 * one they end in [DocumentNotRead]. Nothing here knows what any document is about.
 */
class DocumentReader(
    repoRoot: Path,
    private val steps: FoundrySteps = FoundrySteps(ProviderReaderSeats())
) {
    private val root = repoRoot.toAbsolutePath().normalize()
    private val home = root.resolve(".atropos/reader")

    fun read(text: String): DocumentReading {
        val source = keep("document", text)
        Narrate.atomize.stage("reading ${text.lines().size} lines for what they ask")
        val reading = DocumentReading.of(steps.run("read", listOf(source), work("read", listOf(source)), home.resolve("answers")))
        Narrate.atomize.headlineCount("demands understood", reading.atoms.size)
        reading.atoms.forEachIndexed { index, atom ->
            Narrate.atomize.item(index + 1, reading.atoms.size, atom.id, "${atom.strength}: ${atom.statement.take(SHOWN)}")
        }
        return reading
    }

    /** Holds what [documents] (text by name) ask for against everything in the folder [built]. */
    fun complete(documents: Map<String, String>, built: Path): CompletionReport {
        if (documents.isEmpty()) throw DocumentNotRead("no document says what was intended")
        val folder = built.toAbsolutePath().normalize()
        if (!Files.isDirectory(folder)) throw DocumentNotRead("there is nothing to check at $folder")
        val sources = documents.map { (name, text) -> keep(name, text) to name }
        val files = sources.map { it.first }
        Narrate.verify.stage("holding ${documents.size} documents against ${folder.fileName}")
        val result = steps.run("complete", files, work("complete$folder", files), home.resolve("answers"), folder)
        return CompletionReport.of(result, sources.associate { (file, name) -> file.toString() to name })
            .also { Narrate.verify.headline(it.summary) }
    }

    /** The text as the Foundry gets it: byte for byte what was handed in, in a folder named after its content. */
    private fun keep(name: String, text: String): Path {
        if (text.isBlank()) throw DocumentNotRead("$name holds no text")
        if (Files.isSymbolicLink(home) || Files.isSymbolicLink(home.parent)) throw DocumentNotRead("$home leads out of the repository")
        // What was read, asked and answered belongs to whoever runs this, not into the history of the project.
        val ignored = home.resolve(".gitignore")
        if (!Files.exists(ignored)) {
            Files.createDirectories(home)
            AppFileHelper.writeAtomic(ignored, "*\n")
        }
        val file = home.resolve("documents").resolve(digest(name + "\n" + text)).resolve("text.txt")
        if (!Files.isRegularFile(file)) {
            Files.createDirectories(file.parent)
            AppFileHelper.writeAtomic(file, text)
        }
        return file
    }

    private fun work(what: String, sources: List<Path>): Path =
        home.resolve("steps").resolve(digest(what + sources.joinToString("\n")))

    private fun digest(text: String): String = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }.take(24)

    private companion object {
        const val SHOWN = 90
    }
}

package atropos.core.dag

import atropos.core.AtroposRepoRootLocator
import atropos.core.specgraph.DocumentNotRead
import atropos.core.specgraph.DocumentReader
import atropos.core.specgraph.DocumentReading
import atropos.core.specgraph.DocumentText
import atropos.core.specgraph.ReadAtom
import atropos.core.specgraph.ReadingKinds
import java.nio.charset.StandardCharsets
import java.nio.file.Path
import java.security.MessageDigest

/**
 * Takes a document in: its text and sections are stored, and what it asks for goes into the graph.
 * What that is, [read] says. A document nobody could read is stored, and the errors say so.
 */
class DocumentIngestionService(
    private val repoRoot: Path = AtroposRepoRootLocator.resolve(),
    private val dagService: DagService = DagService(DagStore(repoRoot), repoRoot),
    private val read: (String) -> DocumentReading = { DocumentReader(repoRoot).read(it) }
) {
    private val supportedFormats =
        setOf("txt", "md", "json", "yaml", "yml", "xml", "csv", "kt", "kts", "java", "gradle", "properties", "pdf", "docx")

    data class IngestionResult(
        val document: SourceDocument?,
        val requirements: List<ExtractedRequirement>,
        val errors: List<String>,
        /** What only the author of the document can answer. */
        val questions: List<String> = emptyList()
    ) {
        val success: Boolean get() = errors.isEmpty()
    }

    fun ingestFile(filePath: String): IngestionResult {
        val file = repoRoot.resolve(filePath).toAbsolutePath().normalize()
        val format = file.fileName.toString().substringAfterLast('.', "").lowercase()
        if (format !in supportedFormats) {
            return IngestionResult(null, emptyList(), listOf("unsupported format: $format (supported: $supportedFormats)"))
        }
        val text = try {
            DocumentText.of(file)
        } catch (closed: DocumentNotRead) {
            return IngestionResult(null, emptyList(), listOf(closed.message.orEmpty()))
        }
        val sha256 = sha256(text)
        val document = SourceDocument(
            id = "doc-${sha256.take(16)}",
            sha256 = sha256,
            size = text.length.toLong(),
            format = format,
            originalPath = file.toString(),
            sections = sections(text.lines(), format)
        )
        DagStore(repoRoot).saveDocument(document)
        val reading = try {
            read(text)
        } catch (nobody: DocumentNotRead) {
            return IngestionResult(document, emptyList(), listOf("stored, but not read: ${nobody.message}"))
        }
        val requirements = requirements(document, reading.workable)
        dagService.putDemands(document.originalPath, requirements.filter { it.priority < PERMITTED }.map(::node))
        return IngestionResult(document, requirements, emptyList(), reading.questions)
    }

    private fun requirements(document: SourceDocument, atoms: List<ReadAtom>): List<ExtractedRequirement> {
        val numbers = atoms.associate { it.number to it.id }
        val before = OrderWithoutCircles.among(atoms.map { it.id }, atoms.map { atom -> atom.needs.mapNotNull(numbers::get) })
        return atoms.mapIndexed { index, atom ->
            ExtractedRequirement(
                id = atom.id,
                sourceDocumentId = document.id,
                sourceSectionId = document.sections.lastOrNull { it.startLine <= atom.lineStart }?.sectionId.orEmpty(),
                sourceCoordinates = atom.coordinates,
                canonicalWording = atom.statement,
                normalizedWording = atom.statement,
                type = ReadingKinds.type(atom.kinds),
                classification = if (PLAIN in atom.ways) RequirementClassification.EXPLICIT else RequirementClassification.INFERRED,
                priority = PRIORITIES[atom.strength] ?: PERMITTED,
                dependencies = before[index].map { atoms[it].id },
                acceptanceCriteria = atom.quote
            )
        }.distinctBy { it.id }
    }

    private fun node(requirement: ExtractedRequirement): DAGNode = DAGNode(
        id = requirement.id,
        requirementId = requirement.id,
        dependencies = requirement.dependencies,
        wording = requirement.canonicalWording
    )

    private fun sections(lines: List<String>, format: String): List<SourceSection> {
        val starts = listOf(0 to "root") + lines.mapIndexedNotNull { index, line -> heading(line, format)?.let { index + 1 to it } }
        return starts.mapIndexedNotNull { position, (start, heading) ->
            val end = starts.getOrNull(position + 1)?.let { it.first - 1 } ?: lines.size
            if (end <= start) return@mapIndexedNotNull null
            SourceSection(
                sectionId = "sec-${sha256(heading).take(8)}",
                heading = heading,
                startLine = start + 1,
                endLine = end,
                content = lines.subList(start, end).joinToString("\n").take(SHOWN),
                coordinates = "L${start + 1}-L$end"
            )
        }
    }

    private fun heading(line: String, format: String): String? =
        (if (format in CODE) CODE_HEADING else HEADING).find(line.trim())?.let { it.groupValues[1].trim() }

    private fun sha256(text: String): String = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(StandardCharsets.UTF_8)).joinToString("") { "%02x".format(it) }

    private companion object {
        /** The reading that takes the words as they stand. What only the others saw was not said outright. */
        const val PLAIN = "mechanical"
        const val PERMITTED = 9
        const val SHOWN = 500
        val PRIORITIES = mapOf("must" to 1, "should" to 5, "may" to PERMITTED)
        val CODE = setOf("kt", "kts", "java")
        val HEADING = Regex("^#{1,6}\\s+(.+)$")
        val CODE_HEADING = Regex("^//\\s*#{1,6}\\s+(.+)$")
    }
}

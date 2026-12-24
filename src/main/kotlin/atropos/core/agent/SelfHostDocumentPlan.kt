/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.agent

import atropos.core.factory.CanonicalAtomRecord
import atropos.core.factory.CanonicalAtomization
import atropos.core.factory.SpecGraphAtomizer
import atropos.core.ingest.AttachmentReader
import atropos.core.ingest.IngestTerritory
import atropos.core.ingest.MentionResolution
import atropos.core.specgraph.DocumentNotRead
import atropos.core.thinking.Narrate
import java.nio.file.Files
import java.nio.file.Path

/**
 * The document a self-host goal was pointed at, turned into atoms.
 *
 * A self-host run used to get the same three-node cradle DAG whatever the
 * operator asked for. Attaching a four-hundred-atom specification and asking
 * ATROPOS to build it produced: probe the tree, write one marker file, write
 * its test. The document reached the run as `record.task.take(80)` -- a label
 * on the DAG. It was never read.
 *
 * Finding the document is deliberately narrow -- a path that exists, inside
 * territory, with an extension something can read. A goal that names none gets
 * null here and the cradle DAG from the caller. A document that is there and
 * could not be read whole, or that nobody could understand, ends in
 * [DocumentNotRead]: a run on anything else would finish and look like it had
 * done what the document asks.
 */
class SelfHostDocumentPlan(
    private val repoRoot: Path,
    /**
     * Atomization, as a function.
     *
     * A seam rather than the class itself so a test can state the atoms and
     * assert the graph without a python interpreter, a SpecGraph checkout, or
     * a model.
     */
    private val atomize: (Path, String, String) -> CanonicalAtomization =
        { root, source, fingerprint -> SpecGraphAtomizer().atomizeToRecords(root, source, fingerprint) },
    /**
     * The reader, with a far higher ceiling than the prompt path uses.
     *
     * [AttachmentReader]'s default clips at 200,000 characters because that is
     * how much of a file belongs in one model request without crowding out the
     * operator's own words. The Foundry divides this text into questions of its
     * own, and clipping it here would drop the atoms below the cut from a plan
     * that would then finish and be wrong. The ingest ceiling still bounds what
     * may enter at all.
     */
    private val attachmentReader: AttachmentReader = AttachmentReader(maxPromptChars = MAXIMUM_DOCUMENT_CHARACTERS),
    private val maximumAtoms: Int = DEFAULT_MAXIMUM_ATOMS,
    private val territory: IngestTerritory = IngestTerritory(repoRoot)
) {

    /**
     * @param label what the atoms came from, for a human reading the trace: a
     *   file name when a path was named, and the goal itself when the prompt
     *   carried the document inline.
     * @param source the file, when there was one. Null is not a failure -- it
     *   is the normal case once the CLI has expanded a mention.
     */
    data class Atomized(
        val label: String,
        val source: Path?,
        val text: String,
        val atoms: List<CanonicalAtomRecord>,
        val evidenceLine: String
    )

    /** A document as it stands now. [source] is null when the prompt carried it inline. */
    data class Document(val label: String, val source: Path?, val text: String)

    /** The document [task] names or carries, or null when it is an instruction without one. */
    fun document(task: String): Document? {
        val source = locate(task)
        val label = source?.fileName?.toString() ?: "the goal prompt"

        // Either the path the operator named, or the document the CLI already
        // expanded on their behalf.
        //
        // The second is the normal case and it is what an end-to-end run
        // found: by the time a self-host goal exists, `@spec.md` has been
        // replaced with the file's contents, so the goal's task was 45,518
        // characters of specification with no filename anywhere in it. Looking
        // for a path found nothing, and a run against a four-hundred-atom
        // document silently got the three-node cradle graph -- the exact
        // failure this class was written to remove, one layer further out.
        // Unit tests could not catch it because they were the ones supplying
        // the path.
        val text = if (source != null) readFile(source) else task.takeIf { looksLikeADocument(it) } ?: return null
        return Document(label, source, text)
    }

    /** The atoms of the document [task] names, or null when it names none. */
    fun atomize(goalId: String, task: String): Atomized? {
        val document = document(task)
        if (document == null) {
            Narrate.ingest.skipped("the goal prompt", "the goal states an instruction, not a document")
            return null
        }
        val (label, source, text) = document
        Narrate.ingest.stage("self-host goal $goalId atomizing $label")
        Narrate.ingest.counted("characters read", text.length)

        val atomization = atomize(repoRoot, text, fingerprint(text))
        if (!atomization.usable) throw DocumentNotRead("$label: ${atomization.evidenceLine}")

        val atoms = atomization.atoms.take(maximumAtoms)
        if (atoms.size < atomization.atoms.size) {
            Narrate.atomize.trouble(
                "${atomization.atoms.size} atoms is over the per-run ceiling of $maximumAtoms",
                "planning the first $maximumAtoms; the check at the end finds the rest missing and plans it"
            )
        }
        Narrate.atomize.headlineCount("atoms to plan", atoms.size, of = atomization.atoms.size)
        return Atomized(label, source, text, atoms, atomization.evidenceLine)
    }

    /**
     * Whether this prompt is a document rather than an instruction.
     *
     * Length is the whole test, and it is a blunt one on purpose. "Make
     * ATROPOS build itself" is a sentence; an expanded attachment is tens of
     * thousands of characters. Anything subtler -- looking for headings, for
     * bullet structure, for a title -- would be a classifier guessing at
     * intent, and guessing wrong in the quiet direction means silently
     * planning the cradle graph again.
     *
     * A wrong guess in the other direction costs a reading of a long
     * instruction, whose demands are then the steps.
     */
    private fun looksLikeADocument(task: String): Boolean =
        task.length >= MINIMUM_DOCUMENT_CHARACTERS

    private fun readFile(source: Path): String {
        val attachment = attachmentReader.read(
            MentionResolution.Resolved(source, source.fileName.toString().substringAfterLast('.', ""))
        ) ?: throw DocumentNotRead("${source.fileName} could not be opened")
        // A plan built from the first fifth of a specification is a plan that will finish and be wrong.
        if (attachment.truncated) throw DocumentNotRead("${source.fileName} is too long to be read whole")
        return attachment.text?.takeIf { it.isNotBlank() }
            ?: throw DocumentNotRead("no words could be taken out of ${source.fileName}")
    }

    private fun fingerprint(text: String): String =
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(16)

    /**
     * The document [task] names.
     *
     * Both spellings, because the operator writes one and the CLI may have
     * rewritten it into the other: `@docs/spec.md` as typed, and the bare path
     * once the mention machinery has stripped the sigil.
     *
     * Bounded by [IngestTerritory], which is already the one owner of "where
     * may this install read from" -- the launch directory, `ATROPOS_INGEST_ROOTS`
     * and the Termux shared-storage links when they exist (AGENTS.md 0.7).
     * Restricting this to the repository instead would have been simpler and
     * would have refused the actual case: an operator who attaches a
     * specification out of their phone's Downloads folder. Traversal out of
     * every granted root is refused rather than normalised, because a `..` in
     * a goal prompt is not a typo worth being helpful about.
     */
    private fun locate(task: String): Path? {
        val roots = (listOf(repoRoot) + territory.paths())
            .map { it.toAbsolutePath().normalize() }
            .distinct()

        return CANDIDATE_PATTERN.findAll(task)
            .map { it.value.removePrefix("@").trim(',', ';', ')', '"', '\'') }
            .filter { it.isNotBlank() }
            .flatMap { candidate ->
                roots.asSequence().mapNotNull { root ->
                    runCatching { root.resolve(candidate).normalize() }
                        .getOrNull()
                        ?.takeIf { it.startsWith(root) }
                }
            }
            .firstOrNull { Files.isRegularFile(it) }
    }

    companion object {
        /**
         * A ceiling on the graph of one round.
         *
         * Not a judgement about the document: a node is a directory entry, a
         * meta file and a share of an advance budget, and several thousand of
         * them on a phone is a run that cannot finish. What is over the ceiling
         * comes in the next round, because the goal is held against the whole
         * document before it counts as done.
         */
        const val DEFAULT_MAXIMUM_ATOMS = 600

        /** Well above any specification, well below the 8 MiB ingest ceiling. */
        private const val MAXIMUM_DOCUMENT_CHARACTERS = 4_000_000

        /**
         * Below this, a prompt is an instruction and not a document.
         *
         * Two thousand characters is several paragraphs -- far longer than
         * anyone types into a goal, far shorter than any specification worth
         * atomizing.
         */
        private const val MINIMUM_DOCUMENT_CHARACTERS = 2_000

        /** `@path/to/file.ext` or the bare path, with a readable extension. */
        private val CANDIDATE_PATTERN = Regex("""@?[\w./\-]+\.(?:md|txt|docx|pdf)\b""", RegexOption.IGNORE_CASE)
    }
}

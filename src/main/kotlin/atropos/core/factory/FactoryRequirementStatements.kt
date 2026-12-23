/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.factory

import atropos.core.orchestration.RequestPassages

/**
 * Renders what a factory run was asked for as modal requirement sentences.
 *
 * The requirements document was written entirely as `key=value` lines. That is
 * readable, but SpecGraph's `AtomService.extract_document` keys on modal
 * requirement sentences — MUST, SHALL — and a document containing none yields
 * zero atoms. Measured directly against the atomizer:
 *
 * ```
 * ATROPOS-shaped requirements -> atoms: 0
 * modal-verb requirements     -> atoms: 2
 * ```
 *
 * So the canonical atomizer could never have planned a factory run: it was
 * handed a document it is structurally unable to read, returned nothing, and the
 * internal extractor silently planned instead. The `key=value` block is kept —
 * other readers parse it — and the modal statements are added alongside it.
 *
 * Every sentence of the request stands there in its own words. Taking single words out of it
 * instead gave requirements such as "The cli MUST support called.", which nobody asked for,
 * and lost the sentence that said what was meant.
 *
 * Deterministic and pure. The same request must produce byte-identical text, or
 * the document hash changes between runs and the lineage check that ties an
 * atomization to its prompt fails on a document that did not meaningfully
 * change.
 */
object FactoryRequirementStatements {

    /**
     * The request as a `## Requirements` section.
     *
     * MUST rather than SHALL throughout. Both are modal, but mixing them implies
     * a distinction in obligation that nothing here intends, and a generated
     * document should not invent a hierarchy the prompt never stated.
     */
    fun render(intent: AppIntent, request: String): String = buildString {
        appendLine("## Requirements")
        appendLine()
        statements(intent, request).forEach { appendLine(it) }
    }.trimEnd()

    /**
     * The individual sentences, in a stable order.
     *
     * Ordered as: what the artifact is, then the passages of the request in the
     * order the operator said them, then the invariants that hold regardless of
     * the prompt.
     */
    fun statements(intent: AppIntent, request: String): List<String> = buildList {
        add("The ${intent.kind} named ${intent.name} MUST be generated from the user request.")

        RequestPassages.of(request).forEach { passage ->
            val end = if (passage.text.last() in ".!?") "" else "."
            add("The ${intent.kind} MUST do what passage ${passage.number} of the request says: ${passage.text}$end")
        }

        // Invariants. Present on every run, and stated as requirements rather
        // than as metadata so they are atomized alongside the request -- these
        // are the ones that must not be quietly dropped when a plan is trimmed.
        add("The generated source MUST compile.")
        add("The generated executable tests MUST pass.")
        add("The generated project MUST NOT mutate the host repository outside its own territory.")
        add("Provider prose MUST NOT execute directly as a command.")
        add("The run MUST record evidence sufficient for an independent audit.")

        // Universal System Constraints: Chaos Gate, Persistence Gate, and Strict Serialization
        add("Any generated state machine, WAL, or consensus module MUST satisfy The Chaos Gate by including adversarial unit tests verifying recovery from truncated files, corrupted byte frames, and simulated network partitions.")
        add("Any system involving file I/O or databases MUST satisfy The Persistence Gate by generating a write-restart-read integration test with in-memory-only mock tests strictly forbidden for storage logic.")
        add("File generation and serialization MUST enforce explicit raw string literals and strict byte-level encoding standardizing newline escaping to prevent disk serialization mismatches.")
    }
}

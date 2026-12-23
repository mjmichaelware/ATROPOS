/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.cli

import atropos.core.nl.MentionExpansion
import atropos.core.nl.NlEntryPipeline

/**
 * The documents a typed line mentions.
 *
 * @param refusal set when the line would build something from a document that could not be read.
 */
class MentionedDocuments private constructor(private val mentions: MentionExpansion?, builds: Boolean) {
    val notice: String? = mentions?.notice()
    val refusal: String? = mentions?.unread?.takeIf { builds && it.isNotEmpty() }
        ?.let { "nothing was started, because a document is missing: ${it.joinToString("; ")}" }

    /** [text] with each document in the place where it was mentioned. */
    fun applyTo(text: String): String = mentions?.applyTo(text) ?: text

    companion object {
        /** What these are given is run by another program, where an `@` has a meaning of its own. */
        private val RUNS_A_PROGRAM = setOf("/shell", "/git", "/cd", "/ls")
        private val BUILDS = setOf("/factory", "/app", "/goal", "/self-host", "self-host", "/self", "self")

        /** @param command the words of [typed], beginning with the command they belong to. */
        fun read(typed: String, command: List<String>, pipeline: NlEntryPipeline): MentionedDocuments {
            val verb = command.first().lowercase()
            if ('@' !in typed || verb in RUNS_A_PROGRAM) return MentionedDocuments(null, builds = false)
            val builds = verb in BUILDS || (verb == "/agent" && command.getOrNull(1)?.lowercase() == "self-host")
            return MentionedDocuments(pipeline.expandMentions(typed, whole = verb.startsWith("/")), builds)
        }
    }
}

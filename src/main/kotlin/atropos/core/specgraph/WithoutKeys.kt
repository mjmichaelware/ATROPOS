/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.specgraph

import atropos.core.security.IssuedKeyFormats
import atropos.core.security.RedactionFilter
import atropos.core.thinking.Narrate

/**
 * What a model gets to see of a question: all of it, except lines that hold a real key.
 *
 * Only keys that are certain count here: those of this machine and those a service gave a fixed form.
 * A guess by names would black out every sentence such as "Password: at least eight characters",
 * and then nobody could understand a text about signing in.
 */
internal object WithoutKeys {
    private const val HIDDEN = "<a key stood here>"

    fun shown(question: String): String {
        kind(question) ?: return question
        var hidden = 0
        val shown = question.lines().joinToString("\n") { line ->
            if (kind(line) == null) line else {
                hidden++
                RedactionFilter().redact(line).takeIf { kind(it) == null } ?: HIDDEN
            }
        }
        kind(shown)?.let { throw DocumentNotRead("the text holds a $it; take it out before a model reads it") }
        Narrate.atomize.trouble("$hidden lines hold a key", "the model does not get to see it")
        return shown
    }

    private fun kind(text: String): String? = IssuedKeyFormats.find(text)
        ?: RedactionFilter.defaultRegistry.findLeaks(text).firstOrNull()?.let { "key of this machine ($it)" }
}

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.specgraph

import org.json.JSONObject

/** Where something was found, in the words that stand there. The Foundry checked that they do. */
data class Sight(val path: String, val lines: String, val words: String)

/** One demand and what was found of it. [state] is kept, partly, broken, missing or unclear. */
data class FoundAtom(
    val document: String,
    val strength: String,
    val statement: String,
    val lines: String,
    val state: String,
    val sights: List<Sight>,
    val why: String
) {
    val kept: Boolean get() = state == KEPT

    /** Whether the work is unfinished without it. What a text only permits may be left out. */
    val open: Boolean get() = !kept && strength != "may"

    companion object {
        const val KEPT = "kept"
    }
}

/** What some documents ask for, held against what was made. Says what stands there, not that it runs. */
data class CompletionReport(
    val complete: Boolean,
    val found: List<FoundAtom>,
    val questions: List<String>,
    /** Made, and not asked for by anything that was read. */
    val unasked: List<String>,
    val notRead: Map<String, String>,
    val independent: Boolean
) {
    val open: List<FoundAtom> get() = found.filter { it.open }

    val summary: String get() {
        val left = found.filter { it.open }.groupingBy { it.state }.eachCount().entries.joinToString(", ") { "${it.value} ${it.key}" }
        return "${found.count { it.kept }} of ${found.size} demands found" + (if (left.isEmpty()) "" else ", $left") +
            (if (questions.isEmpty()) "" else ", ${questions.size} questions open") +
            (if (independent) "" else "; the same model read and checked")
    }

    fun render(): String = buildString {
        appendLine(if (complete) "COMPLETE: $summary" else "NOT COMPLETE: $summary")
        found.sortedBy { it.kept }.forEach { atom ->
            appendLine("  [${atom.state}] ${atom.statement}  (${atom.document}, lines ${atom.lines}; ${atom.strength})")
            atom.sights.distinct().forEach { appendLine("      ${it.path}:${it.lines}  ${it.words}") }
            if (atom.why.isNotEmpty()) appendLine("      ${atom.why}")
        }
        questions.forEach { appendLine("  [question] $it") }
        unasked.forEach { appendLine("  [nobody asked for] $it") }
        notRead.forEach { (path, why) -> appendLine("  [not read] $path: $why") }
        append("Found means that the words stand there. It does not prove that they work.")
    }

    companion object {
        /** [names] turns the files that were read back into what the operator called them. */
        fun of(result: JSONObject, names: Map<String, String>): CompletionReport = CompletionReport(
            complete = result.getBoolean("complete"),
            found = result.objects("found").map { atom ->
                FoundAtom(
                    document = names.getValue(atom.getString("document")),
                    strength = atom.getString("strength"),
                    statement = atom.getString("statement"),
                    lines = atom.getString("asked_on_lines"),
                    state = atom.getString("state"),
                    sights = atom.objects("seen").filter { it.getString("path").isNotEmpty() }
                        .map { Sight(it.getString("path"), it.getString("lines"), it.getString("words")) },
                    why = atom.getString("why")
                )
            },
            questions = result.objects("questions").map {
                "${names.getValue(it.getString("document"))}, lines ${it.getString("lines")}: ${it.getString("question")}"
            },
            unasked = result.texts("unasked"),
            notRead = result.getJSONObject("not_read").let { files -> files.keySet().sorted().associateWith(files::getString) },
            independent = result.getBoolean("independent")
        )
    }
}

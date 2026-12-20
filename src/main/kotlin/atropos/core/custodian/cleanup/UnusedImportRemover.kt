// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.custodian.cleanup

import atropos.core.doctor.reachability.SourceLanguage

/**
 * SD12-AF-06. Rewrites a file without its unused imports. A statement whose names are all unused
 * is deleted; a statement with some used names is rewritten to keep only those. Everything else in
 * the file is left byte-for-byte as it was, line endings included.
 */
object UnusedImportRemover {

    /** The new text, or null when nothing in [statements] is unused. */
    fun remove(text: String, statements: List<ImportStatement>): String? {
        val targets = statements.filter { it.unused.isNotEmpty() }
        if (targets.isEmpty()) return null
        val newline = if (text.contains("\r\n")) "\r\n" else "\n"
        val lines = text.split(newline).toMutableList()
        for (statement in targets.sortedByDescending { it.firstLine }) {
            val range = (statement.firstLine - 1) until statement.lastLine
            val kept = statement.names.filter { it.used }
            val indent = lines[range.first].takeWhile { it == ' ' || it == '\t' }
            val replacement = if (kept.isEmpty()) emptyList() else listOf(indent + rewrite(statement, kept))
            range.reversed().forEach { lines.removeAt(it) }
            lines.addAll(range.first, replacement)
        }
        return lines.joinToString(newline)
    }

    private fun rewrite(statement: ImportStatement, kept: List<ImportedName>): String = when (statement.language) {
        SourceLanguage.KOTLIN -> error("a Kotlin import statement names one symbol; it is either kept whole or removed")
        SourceLanguage.TYPESCRIPT -> {
            val default = kept.firstOrNull { it.original == "default" }?.local
            val namespace = kept.firstOrNull { it.original == "*" }?.let { "* as ${it.local}" }
            val named = kept.filter { it.original != "default" && it.original != "*" }
                .joinToString(", ") { if (it.aliased) "${it.original} as ${it.local}" else it.local }
            val clause = listOfNotNull(default, namespace, named.takeIf { it.isNotEmpty() }?.let { "{ $it }" }).joinToString(", ")
            "import ${if (statement.typeOnly) "type " else ""}$clause from '${statement.module}';"
        }
        SourceLanguage.PYTHON -> {
            val parts = kept.joinToString(", ") { if (it.aliased) "${it.original} as ${it.local}" else it.original }
            if (statement.module.isEmpty()) "import $parts" else "from ${statement.module} import $parts"
        }
    }
}

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.specgraph

import java.security.MessageDigest
import org.json.JSONObject

/** One thing a text asks for, with the lines that ask for it. [ways] are the readings that found it. */
data class ReadAtom(
    val number: Int,
    val strength: String,
    val statement: String,
    val lineStart: Int,
    val lineEnd: Int,
    val quote: String,
    val ways: List<String>,
    val kinds: List<String>,
    /** The atoms that have to be there before this one can be made. */
    val needs: List<Int>
) {
    val id: String get() = idOf(statement)
    val coordinates: String get() = "L$lineStart-L$lineEnd"

    companion object {
        /** The same demand has the same id in every document and in every run. */
        fun idOf(statement: String): String = "req-" + MessageDigest.getInstance("SHA-256")
            .digest(statement.trim().toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }.take(16)
    }
}

/** What a text was understood to ask for. [questions] is what it leaves open, for whoever wrote it. */
data class DocumentReading(
    val sourceSha256: String,
    val atoms: List<ReadAtom>,
    val questions: List<String>,
    /** Atoms that contradict each other while the text does not say which one stands. Only its author can. */
    val disputed: Set<Int> = emptySet(),
    /** Whether somebody other than the reader checked the reading. */
    val independent: Boolean,
    val readers: List<String>,
    val witnesses: List<String>
) {
    /** What can be worked on now. */
    val workable: List<ReadAtom> get() = atoms.filterNot { it.number in disputed }

    companion object {
        fun of(result: JSONObject): DocumentReading {
            val needs = result.objects("links").filter { it.getString("kind") == "NEEDS" }
                .groupBy({ it.getInt("first") }, { it.getInt("second") })
            return DocumentReading(
                sourceSha256 = result.getString("source_sha256"),
                atoms = result.objects("atoms").map { atom ->
                    val number = atom.getInt("number")
                    ReadAtom(
                        number = number,
                        strength = atom.getString("strength"),
                        statement = atom.getString("statement"),
                        lineStart = atom.getInt("line_start"),
                        lineEnd = atom.getInt("line_end"),
                        quote = atom.getString("quote"),
                        ways = atom.texts("readings"),
                        kinds = atom.texts("kinds"),
                        needs = needs[number].orEmpty().distinct()
                    )
                },
                questions = result.objects("questions").map { "lines ${it.getString("lines")}: ${it.getString("question")}" },
                disputed = result.getJSONArray("disputed").let { all -> (0 until all.length()).map(all::getInt).toSet() },
                independent = result.getBoolean("independent"),
                readers = result.texts("readers"),
                witnesses = result.texts("witnesses")
            )
        }
    }
}

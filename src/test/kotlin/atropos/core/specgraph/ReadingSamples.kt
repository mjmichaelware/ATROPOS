/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.specgraph

/** Readings as a test states them, for whatever comes after the reading. */
internal fun readAtom(
    number: Int,
    statement: String,
    strength: String = "must",
    needs: List<Int> = emptyList(),
    kinds: List<String> = emptyList(),
    ways: List<String> = listOf("furthest", "mechanical", "story")
): ReadAtom = ReadAtom(number, strength, statement, number, number, statement, ways, kinds, needs)

internal fun readingOf(vararg atoms: ReadAtom, questions: List<String> = emptyList(), disputed: Set<Int> = emptySet()): DocumentReading =
    DocumentReading("a".repeat(64), atoms.toList(), questions, disputed, true, listOf("one"), listOf("two"))

internal fun foundAtom(statement: String, state: String = FoundAtom.KEPT, document: String = "the request", strength: String = "must"): FoundAtom =
    FoundAtom(document, strength, statement, "1", state, emptyList(), "")

internal fun reportOf(vararg found: FoundAtom, questions: List<String> = emptyList()): CompletionReport =
    CompletionReport(questions.isEmpty() && found.none { it.open }, found.toList(), questions, emptyList(), emptyMap(), true)

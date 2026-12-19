// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.reality

import atropos.core.verification.AssertionVocabulary

enum class RealityDefect(val check: String) {
    ASSERTION_FREE("assertion-free-test"),
    TAUTOLOGICAL("tautological-assertion"),
    MOCK_ONLY("mock-only-test")
}

data class RealityFinding(val defect: RealityDefect, val test: String, val firstLine: Int, val lastLine: Int, val message: String)

/**
 * SD12-AF-05: a test counts only if it touches reality. It must assert something (directly or
 * through a local helper), its assertions must be able to fail, and once mock set-up and
 * hand-written fakes are set aside it must still reach a real production symbol. With an empty
 * [scope] (no production index available, e.g. a lone generated file) the third check is skipped.
 */
object TestRealityScanner {
    private val QUALIFIED = Regex("""\batropos\.(?:\w+\.)*[A-Z]\w*""")
    private val REPO_PROBE = Regex(
        """Class\.forName\([\s\S]*"atropos\.|"atropos\.[\w.]+"[\s\S]*Class\.forName\(|\bFile\(\s*"(?:src|core|scripts)/|\bPaths?\.(?:of|get)\(\s*"(?:src|core|scripts)/"""
    )
    private val SOURCE_PATH = Regex(""""(?:src/main|core/src)/""")
    private val FILE_READ = Regex("""\b(?:readString|readText|readLines|readAllLines|walkTopDown|walk)\s*\(""")
    private val IDENT = Regex("""\b[A-Za-z_]\w*\b""")
    private val ASSERT_NAMES = Regex("""\b(assertTrue|assertFalse|assert|assertEquals|assertSame|assertNotNull|assertContentEquals)\s*\(""")

    fun scan(source: String, scope: Set<String>): List<RealityFinding> {
        val file = KotlinTestSource(source)
        val stripped = stripMocks(file.code)
        val readsRepo = SOURCE_PATH.containsMatchIn(file.usage)
        val asserting = file.functions.filter { !it.isTest && AssertionVocabulary.ASSERTION_CALL.containsMatchIn(file.code.slice(it.body)) }
            .map { it.name }.toMutableSet()
        val real = scope.toMutableSet()
        var grew = true
        while (grew) {
            grew = false
            for (f in file.functions.filter { !it.isTest }) {
                val seg = file.code.slice(f.body)
                if (f.name !in asserting && asserting.any { calls(seg, it) }) { asserting += f.name; grew = true }
                val seen = stripped.slice(f.declaration)
                val reaches = (idents(seen) - f.name intersect real).isNotEmpty() || QUALIFIED.containsMatchIn(seen) ||
                    REPO_PROBE.containsMatchIn(file.usage.slice(f.declaration)) || (readsRepo && FILE_READ.containsMatchIn(seen))
                if (f.name !in real && reaches) { real += f.name; grew = true }
            }
            for ((name, line) in file.properties) {
                val fake = AssertionVocabulary.MOCK_CALL.containsMatchIn(line)
                if (name !in real && !fake && (idents(line) - name intersect real).isNotEmpty()) { real += name; grew = true }
            }
        }
        return file.functions.filter { it.isTest }.flatMap { f -> judge(file, stripped, f, asserting, real, scope, readsRepo) }
    }

    private fun judge(
        file: KotlinTestSource, stripped: String, f: TestSourceFunction,
        asserting: Set<String>, real: Set<String>, scope: Set<String>, readsRepo: Boolean
    ): List<RealityFinding> {
        val out = mutableListOf<RealityFinding>()
        fun add(defect: RealityDefect, message: String) = out.add(RealityFinding(defect, f.name, f.firstLine, f.lastLine, message))
        val seg = file.code.slice(f.body)
        if (!AssertionVocabulary.ASSERTION_CALL.containsMatchIn(seg) && asserting.none { calls(seg, it) }) {
            add(RealityDefect.ASSERTION_FREE, "`${f.name}` asserts nothing")
        }
        tautologies(seg, file.usage.slice(f.body)).forEach { add(RealityDefect.TAUTOLOGICAL, "`${f.name}`: `$it` can never fail") }
        val reach = stripped.slice(f.body)
        val touches = (idents(reach) intersect real).isNotEmpty() || QUALIFIED.containsMatchIn(reach) ||
            REPO_PROBE.containsMatchIn(file.usage.slice(f.body)) || (readsRepo && FILE_READ.containsMatchIn(reach))
        if (scope.isNotEmpty() && !touches) {
            add(RealityDefect.MOCK_ONLY, "`${f.name}` reaches no real production symbol once mocks and fakes are set aside")
        }
        return out
    }

    fun tautologies(code: String, usage: String): List<String> = ASSERT_NAMES.findAll(code).mapNotNull { m ->
        val name = m.groupValues[1]
        val args = arguments(usage, m.range.last)
        when {
            AssertionVocabulary.CONSTANT_TRUTHS[name]?.let { args.firstOrNull() == it } == true -> "$name(${args[0]})"
            name in AssertionVocabulary.COMPARISONS && args.size >= 2 && args[0] == args[1] && '(' !in args[0] -> "$name(${args[0]}, ${args[1]})"
            name == "assertNotNull" && args.firstOrNull()?.matches(Regex(""""[^"]*"|\d[\w.]*|true|false""")) == true -> "assertNotNull(${args[0]})"
            else -> null
        }
    }.toList()

    private fun arguments(text: String, openAt: Int): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var depth = 0
        for (c in text.substring(openAt + 1)) {
            if (c in "([{") depth++
            if (c in ")]}") { if (depth == 0) { out += cur.toString(); break }; depth-- }
            if (c == ',' && depth == 0) { out += cur.toString(); cur.clear(); continue }
            cur.append(c)
        }
        return out.filter { it.isNotBlank() }.map { it.replace(Regex("""\s+"""), "") }
    }

    private fun stripMocks(code: String): String {
        val text = code.toCharArray()
        for (rx in listOf(AssertionVocabulary.MOCK_BLOCK, AssertionVocabulary.MOCK_CALL)) {
            rx.findAll(code).forEach { m ->
                var depth = 0
                var k = m.range.last
                while (k < code.length) {
                    if (code[k] == '(' || code[k] == '{') depth++
                    if (code[k] == ')' || code[k] == '}') depth--
                    if (depth == 0) break
                    k++
                }
                for (j in m.range.first..minOf(k, code.length - 1)) if (text[j] != '\n') text[j] = ' '
            }
        }
        return String(text)
    }

    private fun calls(segment: String, name: String) = Regex("""\b${Regex.escape(name)}\s*\(""").containsMatchIn(segment)
    private fun idents(text: String) = IDENT.findAll(text).map { it.value }.toSet()
}

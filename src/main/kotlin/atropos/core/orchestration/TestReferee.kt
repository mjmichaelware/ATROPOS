/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.orchestration

import atropos.core.security.RedactionFilter

/** @param wrong true only when the referee said so in a form that could be checked. */
data class TestRuling(val wrong: Boolean, val reason: String)

/**
 * Decides whether a test demands something that nobody asked for. The referee is told the request
 * and the test, and is told that the program is hidden: knowing which verdict would make the
 * program pass is what it must not know. A test stands unless it is ruled wrong.
 */
class TestReferee(private val model: WaveModel) {
    fun rule(request: String, path: String, test: String, claim: String): TestRuling {
        val passages = RequestPassages.of(request)
        val answer = when (val asked = model.ask(question(passages, path, test, claim), "Judging the test $path")) {
            is WaveAnswer.Unavailable -> return TestRuling(false, "nobody could judge the test: ${asked.reason}")
            is WaveAnswer.Text -> asked.text
        }
        val (verdict, number, reason) = VERDICT.find(answer)?.destructured
            ?: return TestRuling(false, "the referee gave no readable verdict")
        val known = number == "none" || number.toIntOrNull() in passages.map { it.number }
        if (!known) return TestRuling(false, "the referee named passage $number, which does not exist")
        return TestRuling(verdict == "WRONG", if (number == "none") reason.trim() else "passage $number: ${reason.trim()}")
    }

    private fun question(passages: List<Passage>, path: String, test: String, claim: String): String = buildString {
        appendLine("You are the referee between a request and a test. The program that is tested is hidden from you on purpose.")
        appendLine("Somebody claims that the test demands something that was not asked for: $claim")
        appendLine("Read what the request means, not only its words, and decide whether the claim is true.")
        appendLine("A test that is not valid code is wrong as well, but only if the fault is in the test itself.")
        appendLine()
        appendLine("Answer with exactly one line, and use 'none' where no single passage decides it:")
        appendLine("RIGHT | passage number | why the request asks for what the test demands")
        appendLine("WRONG | passage number | what the request says instead")
        appendLine()
        appendLine("=== The request ===")
        val redaction = RedactionFilter()
        passages.forEach { appendLine(redaction.redact(it.toString())) }
        appendLine()
        appendLine("=== The test, $path ===")
        appendLine(test.trimEnd())
    }

    private companion object {
        val VERDICT = Regex("""(?m)^\W*(RIGHT|WRONG) \| *\[?(\d+|none)]? *\| *(\S.*)$""")
    }
}

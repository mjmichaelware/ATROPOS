/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.verification

import atropos.core.verification.reality.TestRealityScanner

/** What a test has to be about: the code under test, and what to try on it. */
data class GeneratedTestRequest(
    val target: String,
    val testClass: String,
    val packageName: String,
    val source: String,
    val focus: String
)

/**
 * Writes a Kotlin test for a piece of code. Saying what code should do takes an understanding of it,
 * so this is a slot for a model. Null means it has no answer.
 */
fun interface GeneratedTestAuthor {
    fun write(request: GeneratedTestRequest): String?
}

/** Refuses a written test that could not fail, whoever wrote it. */
object GeneratedTestScreen {
    /** [names] are the production names the test may reach, one of which it must. */
    fun refusals(test: String, target: String, names: Set<String>): List<String> {
        if (!TEST.containsMatchIn(test)) return listOf("it holds no test")
        val standIn = Regex("""\b(?:object|class\s+\w+[^\n{]*?)\s*:\s*[^\n{]*\b${Regex.escape(target)}\b[^\n{]*\{""")
        val own = if (standIn.containsMatchIn(test)) listOf("it tests its own stand-in for $target") else emptyList()
        return own + TestRealityScanner.scan(test, names).map { it.message }
    }

    private val TEST = Regex("""@Test\b""")
}

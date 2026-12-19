// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification

object NamedAssertion {
    fun require(condition: Boolean, invariantName: String, observedValue: Any?) {
        if (!condition) {
            throw IllegalArgumentException("Invariant failed: [$invariantName]. Observed: $observedValue")
        }
    }
}

/**
 * SD12-AF-05: the shared vocabulary of what counts as an assertion in a Kotlin test, so the
 * engine's auditor and the CI gate (scripts/ci/anti_fake/test_reality.py) agree on it.
 */
object AssertionVocabulary {
    /** A call that can fail a test: kotlin.test asserts, expect/fail, check/require, verify, should-matchers. */
    val ASSERTION_CALL = Regex(
        """\b(?:assert\w*|expect\w*|fail|check|checkNotNull|require|requireNotNull|verify|coVerify|confirmVerified|should\w*)\s*[({<]|\s(?:should\w*)\s"""
    )

    /** Asserts whose first argument decides the outcome on its own. */
    val CONSTANT_TRUTHS = mapOf("assertTrue" to "true", "assert" to "true", "assertFalse" to "false")

    /** Asserts comparing their first two arguments; identical plain expressions can never fail. */
    val COMPARISONS = setOf("assertEquals", "assertSame", "assertContentEquals")

    /** Mock framework set-up whose contents are not reality. */
    val MOCK_BLOCK = Regex("""\b(?:every|coEvery|verify|coVerify|whenever|given)\s*(?:\([^)]*\))?\s*\{""")
    val MOCK_CALL = Regex("""\b(?:mockk|mock|relaxedMock|slot|mockkObject|mockkStatic|mockkConstructor)\s*(?:<[^>]*>)?\s*\(""")
}

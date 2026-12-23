/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.factory

import atropos.core.verification.charter.Charter
import kotlin.test.Test
import kotlin.test.assertEquals

@Charter(
    id = "CH-project-language-01",
    guards = ["SD12-AF-02"],
    statement = "If a request names a programming language, then that one is used, and a word that only contains its letters does not count.",
    hit = "Each language is found by its own name in a sentence.",
    miss = "A request for a trustworthy, scalable app is built in Rust or Scala.",
    reviewBy = "2027-06-23"
)
class ProjectLanguageTest {
    @Test
    fun `each language is found by its own name`() {
        listOf(
            ProjectLanguage.PYTHON to "A notes tool, in Python.",
            ProjectLanguage.TYPESCRIPT to "Please use TypeScript for this",
            ProjectLanguage.CSHARP to "I only know C#.",
            ProjectLanguage.CPP to "Write it in C++, please",
            ProjectLanguage.GO to "golang; nothing else",
            ProjectLanguage.RUST to "In Rust (not Java, which I don't trust) and Rust only"
        ).forEach { (language, request) ->
            assertEquals(ProjectLanguage.Detection.Scaffolded(language), ProjectLanguage.detect(request), request)
        }
    }

    @Test
    fun `letters inside another word do not count`() {
        listOf(
            "A trustworthy and scalable notes app",
            "The minimum an adaptable reactive realm needs",
            "Improve how my children pray, with adapted songs"
        ).forEach { assertEquals(ProjectLanguage.Detection.Unstated, ProjectLanguage.detect(it), it) }
    }
}

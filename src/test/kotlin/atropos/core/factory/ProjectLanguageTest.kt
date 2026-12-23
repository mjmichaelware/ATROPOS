/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.factory

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-project-language-01",
    guards = ["SD12-AF-02"],
    statement = "If a request names a programming language, then that one is used, and a word that only contains its letters does not count.",
    hit = "Each language is found by its own name in a sentence.",
    miss = "A request for a trustworthy, scalable app is built in Rust or Scala.",
    reviewBy = "2027-06-23"
)
class ProjectLanguageTest

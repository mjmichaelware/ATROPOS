/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.specgraph

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-document-reader-01",
    guards = ["SD12-AF-02"],
    statement = "If a text about anything at all is read, then its demands come back with their words and lines, and a folder can be held against them.",
    hit = "What was built is found with the words that show it, what was left out is reported missing, and reading again asks nobody.",
    miss = "Only texts about this project are understood, or something counts as built that is not there.",
    reviewBy = "2027-06-23"
)
class DocumentReaderTest

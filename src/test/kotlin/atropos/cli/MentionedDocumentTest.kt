/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.cli

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-mentioned-document-01",
    guards = ["SD12-AF-02"],
    statement = "If a command mentions a document, then it is given the whole text of that document, exactly as it is in the file.",
    hit = "Line breaks, quotes, pipes, other mentions and the last line of a long document arrive unchanged, and a missing document stops a build.",
    miss = "A document is cut, taken for commands, mixed with other files, or replaced by its own file name.",
    reviewBy = "2027-06-23"
)
class MentionedDocumentTest

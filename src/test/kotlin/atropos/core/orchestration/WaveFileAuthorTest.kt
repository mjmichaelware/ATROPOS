/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.orchestration

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-factory-author-01",
    guards = ["SD12-AF-02"],
    statement = "If a factory step writes a file, then the file holds what the model answered to this request, and without an answer there is no file.",
    hit = "The answer reaches the file character for character, whatever words the request contains, and the request reaches the model.",
    miss = "A file appears that nobody wrote for this request, or the words of the author are altered on the way.",
    reviewBy = "2027-06-23"
)
class WaveFileAuthorTest

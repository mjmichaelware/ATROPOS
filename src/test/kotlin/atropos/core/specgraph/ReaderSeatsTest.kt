/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.specgraph

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-reader-seats-01",
    guards = ["SD12-AF-02"],
    statement = "If somebody checks a reading, then it is somebody other than the reader whenever anybody else can answer.",
    hit = "The witness is another provider, the question arrives word for word, and only when nobody else answers the same one checks.",
    miss = "A provider confirms its own reading while another one was free.",
    reviewBy = "2027-06-23"
)
class ReaderSeatsTest

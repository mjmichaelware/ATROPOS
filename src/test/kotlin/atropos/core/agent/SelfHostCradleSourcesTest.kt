/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.agent

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-self-host-sources-01",
    guards = ["SD12-TT-07"],
    statement = "If a self-build replaces its marker in ATROPOS's own source, then nothing that other code uses is lost.",
    hit = "The files in the source are, character for character, what the step would write for the goal they name.",
    miss = "The marker file holds something the step does not write, so the first self-build deletes it and no longer compiles.",
    reviewBy = "2027-06-23"
)
class SelfHostCradleSourcesTest

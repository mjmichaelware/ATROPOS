/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.orchestration

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-factory-run-01",
    guards = ["SD12-AF-02"],
    statement = "If a factory run reports success, then the project it names passed its own check and is committed as it stands.",
    hit = "A wrong program is repaired in the folder that is checked, and the delivered files, hashes and commit are the real ones.",
    miss = "A run succeeds with a failing project, with a check that was weakened, or with a commit or hash that was made up.",
    reviewBy = "2027-06-23"
)
class FactoryRunTest

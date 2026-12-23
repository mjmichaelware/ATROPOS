/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.policy

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-process-input-01",
    guards = ["SD12-AF-08"],
    statement = "If a program is given input, then it can answer before it has read all of it, or read none of it, and the time limit still holds.",
    hit = "Programs that answer line by line, stop early or never read all end with their own result or at the time limit.",
    miss = "Handing over the input waits for a program that waits itself, and the engine stands still without a limit.",
    reviewBy = "2027-06-23"
)
class ProcessInputTest

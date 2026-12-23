/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.neurosymbolic

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-chaos-twin-01",
    guards = ["SD12-AF-02"],
    statement = "If a finished program is reported to stand up to hostile input, then that program was started with such input and did not break off.",
    hit = "A program that breaks off is reported with the input it broke off on, and one that could not be started is not reported as sound.",
    miss = "Random numbers are counted without starting the program, and every program passes.",
    reviewBy = "2027-06-23"
)
class ChaosDigitalTwinRunnerTest

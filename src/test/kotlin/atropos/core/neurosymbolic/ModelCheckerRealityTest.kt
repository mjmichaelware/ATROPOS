// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.neurosymbolic

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-model-checker-01",
    guards = ["SD7-T-141", "SD7-T-140", "SD12-AF-02"],
    statement = "If a state machine is reported as checked, then the TLC model checker must have finished on it without an error.",
    hit = "TLC output with a completion line passes with TLC's own state count; deadlock, a violated property and no TLC at all do not.",
    miss = "A specification passes because it contains the right words, or a state count is invented.",
    reviewBy = "2027-06-23"
)
class ModelCheckerRealityTest

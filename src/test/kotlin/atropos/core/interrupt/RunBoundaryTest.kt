/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.interrupt

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-run-boundary-01",
    guards = ["SD12-AF-02"],
    statement = "If the operator asks a run to stop, then that run stops at its next step and a program it is waiting for ends when the stop is a hard one.",
    hit = "A build loop starts no further step after the request, a sleeping program is ended at once, and a second request later works again.",
    miss = "The request is accepted and the work goes on, or an old request stops a run that began after it.",
    reviewBy = "2027-06-23"
)
class RunBoundaryTest

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.telemetry

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-telemetry-json-01",
    guards = ["SD12-HV-04"],
    statement = "If a record holds quotes, backslashes or line breaks, then its line is still valid JSON that gives the same text back.",
    hit = "A diff with all three survives writing and reading, on a single line.",
    miss = "One line break in a message splits the record and spoils the dataset.",
    reviewBy = "2027-06-23"
)
class TelemetryJsonTest

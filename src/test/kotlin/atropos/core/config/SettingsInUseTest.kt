/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.config

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-settings-in-use-01",
    guards = ["SD12-AF-02"],
    statement = "If a setting is listed as obeyed, then some engine code reads it, and a setting that code reads is listed.",
    hit = "The list equals the settings that the source asks for, and reading the settings file leaves no change receipt.",
    miss = "A safety setting shows as active while nothing reads it.",
    reviewBy = "2027-06-23"
)
class SettingsInUseTest

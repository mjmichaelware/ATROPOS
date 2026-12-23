/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.security

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-issued-keys-01",
    guards = ["SD12-AF-02"],
    statement = "If a text holds a key that a real service issued, then its kind is named; ordinary code and keys made to be public pass.",
    hit = "Every known key format is found, also inside a JSON file, and minified code raises no alarm.",
    miss = "A real key is published, or a normal website cannot be deployed because of a false alarm.",
    reviewBy = "2027-06-23"
)
class IssuedKeyFormatsTest

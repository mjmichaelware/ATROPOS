/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.security

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-credential-notice-01",
    guards = ["SD12-AF-02"],
    statement = "If ATROPOS says at its start which keys it has, then it names keys and nothing else, and does not ask for one where none is needed.",
    hit = "Settings are not listed as keys, and without any key the notice says that a local model works without one.",
    miss = "Somebody with a working local model reads that nothing is set up, or a folder name is announced as a loaded key.",
    reviewBy = "2027-06-23"
)
class CredentialNoticeTest

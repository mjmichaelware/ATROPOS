// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.registry

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-provenance-root-01",
    guards = ["SD12-RP-03"],
    statement = "If a release is built, then it must carry the Merkle root over every document fingerprint, signed with the owner's key, and anyone must be able to verify the root, the signature and any single document offline.",
    hit = "The shipped manifest's recorded root equals the recomputed root, every document's proof verifies against it, a valid Ed25519 signature verifies and a forged or altered one does not, and the CLI exits nonzero on a wrong root or a missing signature.",
    miss = "A changed fingerprint keeps the same root, a proof verifies for a document not in the manifest, a forged signature is accepted, or an unsigned release passes verification without --allow-unsigned.",
    reviewBy = "2027-06-20"
)
class ProvenanceTest

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.policy

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-secret-environment-01",
    guards = ["SD12-AF-08"],
    statement = "If ATROPOS runs a program that a model wrote, then that program finds no key, token or password of the owner in its environment.",
    hit = "A generated program and its check see the ordinary variables and none of the secret ones.",
    miss = "A generated program can read an API key and send it away.",
    reviewBy = "2027-06-23"
)
class SecretEnvironmentTest

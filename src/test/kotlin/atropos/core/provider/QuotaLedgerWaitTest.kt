/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.provider

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-provider-wait-01",
    guards = ["SD12-TT-07"],
    statement = "If a provider fails, then it is left out for exactly as long as that kind of failure calls for, and comes back by itself when waiting can help.",
    hit = "After a timeout or a rate limit the provider is used again within a minute or so; a declined card or a bad key keeps it out.",
    miss = "One timeout shuts a provider out for good, or a declined card is tried again and again.",
    reviewBy = "2027-06-23"
)
class QuotaLedgerWaitTest

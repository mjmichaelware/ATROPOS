/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.datacenter.shipper

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-own-destination-01",
    guards = ["SD12-HV-07"],
    statement = "If records leave this installation, then its owner named the place they go to; nobody's account is built in.",
    hit = "Without a named dataset nothing is sent even with a key, and a named one is the one that is used.",
    miss = "The records of a stranger's installation go to the account of the person who wrote the program.",
    reviewBy = "2027-06-23"
)
class DatasetDestinationTest

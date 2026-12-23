/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.bridge.http

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-local-caller-01",
    guards = ["SD12-AF-08"],
    statement = "If no password is set, then the bridge answers programs and pages on this device and refuses every other website.",
    hit = "A page from localhost and a program get an answer; a page from another site is refused, also when it asks for the terminal.",
    miss = "A website the owner has open in a browser gets a shell on their device.",
    reviewBy = "2027-06-23"
)
class LocalCallerTest

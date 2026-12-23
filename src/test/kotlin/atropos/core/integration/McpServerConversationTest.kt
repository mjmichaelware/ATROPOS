/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.integration

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-mcp-conversation-01",
    guards = ["SD12-AF-02"],
    statement = "If a server is called healthy, then it accepted the greeting that real servers ask for and listed its tools.",
    hit = "A server as strict as the official library is greeted, listed and called, over its input and output and over http.",
    miss = "A server that refused the greeting, never answered or failed at the tool is reported as healthy or its error as a result.",
    reviewBy = "2027-06-23"
)
class McpServerConversationTest

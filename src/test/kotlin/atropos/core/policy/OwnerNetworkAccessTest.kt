/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.policy

import atropos.core.github.GitHubApiClient
import atropos.core.github.GitHubApiTransport
import atropos.core.github.GitHubApiWireResponse
import atropos.core.security.MapSecretSource
import atropos.core.security.SecretSinkKind
import atropos.core.security.SecretSinkMatrix
import atropos.core.sentry.SentryApiClient
import atropos.core.sentry.SentryApiTransport
import atropos.core.sentry.SentryApiWireResponse
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@Charter(
    id = "CH-owner-network-01",
    guards = ["SD12-AF-02"],
    statement = "If a request to a connected service passes the real policy, then the network is switched on, the owner asked, and the address belongs to that service.",
    hit = "With the switch on, GitHub and Sentry are asked through the real gate, and with it off neither is.",
    miss = "The switch changes nothing because a second gate refuses, or it opens an address or a caller it was not meant for.",
    reviewBy = "2027-06-23"
)
class OwnerNetworkAccessTest {
    private val gate = BoundedAgencyGate(ExecutionPolicyEngine(Files.createTempDirectory("owner-network"), localOnly = false))
    private val asked = mutableListOf<String>()

    @AfterTest
    fun reset() = SecretSinkMatrix.resetDefaults()

    private fun switch(on: Boolean) = SecretSinkMatrix.setPermitted(SecretSinkKind.EGRESS_URL, on)

    private fun askGitHub() = GitHubApiClient(
        MapSecretSource(mapOf("GITHUB_TOKEN" to "token")), gate::evaluate,
        GitHubApiTransport { asked += it.url; GitHubApiWireResponse(200, "[]") }
    ).listIssues("owner", "repo")

    private fun askSentry() = SentryApiClient(
        secretSource = MapSecretSource(mapOf("SENTRY_AUTH_TOKEN" to "token")), gate = gate::evaluate,
        transport = SentryApiTransport { asked += it.url; SentryApiWireResponse(200, "[]") }
    ).listUnresolvedIssues("mine", "shop")

    @Test
    fun switched_on_both_services_are_really_asked() {
        switch(on = true)
        assertEquals(200, askGitHub().status)
        assertEquals(200, askSentry().status)
        assertEquals(listOf("api.github.com", "sentry.io"), asked.map { java.net.URI.create(it).host })
    }

    @Test
    fun switched_off_neither_is_and_the_refusal_says_how_to_change_that() {
        switch(on = false)
        for (ask in listOf(::askGitHub, ::askSentry)) {
            assertContains(assertFailsWith<IllegalStateException> { ask() }.message.orEmpty(), "atropos network on")
        }
        assertEquals(emptyList(), asked)
    }

    @Test
    fun the_switch_opens_nothing_else() {
        switch(on = true)
        val owner = ActionActor.HumanOwner
        val agent = ActionActor.HierarchyNode("worker", "w1")
        val refused = listOf(
            Triple(owner, "github", "api.github.com.example.org"),
            Triple(owner, "github", "sentry.io"),
            Triple(owner, "mcp", "api.github.com"),
            Triple(owner, null, "api.github.com"),
            Triple(agent, "github", "api.github.com"),
            Triple(ActionActor.SystemService("AutonomousWaveOrchestrator"), "github", "api.github.com")
        )
        for ((actor, service, host) in refused) {
            assertEquals(AgencyDisposition.APPROVAL_REQUIRED, decide(actor, service, host), "$actor $service $host")
        }
        assertEquals(AgencyDisposition.ALLOWED, decide(owner, "github", "api.github.com"))
    }

    @Test
    fun a_machine_kept_offline_stays_offline() {
        switch(on = true)
        val offline = BoundedAgencyGate(ExecutionPolicyEngine(Files.createTempDirectory("owner-offline"), localOnly = true))
        assertEquals(AgencyDisposition.POLICY_BLOCKED, offline.evaluate(proposal(ActionActor.HumanOwner, "github", "api.github.com")).disposition)
    }

    private fun decide(actor: ActionActor, service: String?, host: String) = gate.evaluate(proposal(actor, service, host)).disposition

    private fun proposal(actor: ActionActor, service: String?, host: String) = ActionProposal(
        actionClass = PolicyActionClass.NETWORK, actor = actor, networkTarget = host,
        metadata = listOfNotNull(service?.let { "integration" to it }).toMap()
    )
}

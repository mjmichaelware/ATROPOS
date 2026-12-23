/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.provider

import atropos.core.ApiKeys
import atropos.core.AtroposConfig
import atropos.core.LakehouseConfig
import atropos.core.RuntimeConfig
import atropos.core.provider.adapter.StaticProviderAdapterRegistry
import atropos.core.security.MapSecretSource
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-provider-keys-01",
    guards = ["SD12-AF-02"],
    statement = "If a provider needs a key, then the list of providers names that key, and routing, status and the start screen follow from whether it is there.",
    hit = "A key that is set makes its own provider usable, a program on this device needs none, and work done in another folder stays there.",
    miss = "A provider is asked for the names of its substitutes, a local-only owner gets no provider at all, or a key of a test ends up in the home folder.",
    reviewBy = "2027-06-23"
)
class ProviderKeysTest {
    private val registry = StaticProviderDescriptorRegistry()
    private val secret = "a-key-that-only-this-test-knows"

    @Test
    fun `no provider asks for the name of another one`() {
        val names = registry.getAll().map { it.id }.toSet()
        registry.getAll().forEach { descriptor ->
            assertTrue(descriptor.requiredEnv.isNotEmpty(), descriptor.id)
            descriptor.requiredEnv.forEach { key ->
                assertFalse(key in names, "${descriptor.id} asks for $key")
                assertEquals(key.uppercase(), key, descriptor.id)
            }
        }
    }

    @Test
    fun `a provider is configured by its own keys and by no others`() {
        val nothing = resolver(emptyMap())
        val tested = registry.getAll().filterNot(nothing::isConfigured)
        assertTrue(tested.size > 10, "${tested.map { it.id }}")
        tested.forEach { descriptor ->
            val own = resolver(descriptor.requiredEnv.associateWith { secret })
            assertTrue(own.isConfigured(descriptor), descriptor.id)
            val others = registry.getAll().flatMap { it.requiredEnv }.toSet() - descriptor.requiredEnv.toSet()
            assertFalse(resolver(others.associateWith { secret }).isConfigured(descriptor), descriptor.id)
        }
    }

    @Test
    fun `the program that asks a provider sees the same key`() {
        listOf("cohere" to "COHERE_API_KEY", "deepinfra" to "DEEPINFRA_API_KEY").forEach { (id, key) ->
            fun configured(environment: Map<String, String>) = StaticProviderAdapterRegistry(registry, environment, MapSecretSource(emptyMap()))
                .getByProviderId(id)!!.status().configured
            assertTrue(configured(mapOf(key to secret)), id)
            assertFalse(configured(emptyMap()), id)
        }
    }

    @Test
    fun `an owner who wants everything on this device gets the local model`() {
        val ledger = InMemoryQuotaLedger(FileQuotaLedger.seedFromDescriptors(registry))
        val decision = RoutePolicy(registry, ledger, AtroposCostPolicy.LOCAL_ONLY)
            .decide(ProviderTask(ProviderTaskKind.CHAT_PROMPT, ApiCapability.CHAT, "hello"))
        assertEquals("ollama", decision.selectedProviderId)
    }

    @Test
    fun `a key added after the first run counts`() {
        val file = Files.createTempDirectory("provider-keys").resolve("quota.tsv").toFile()
        val without = FileQuotaLedger.seedOf(registry.getById("cohere")!!).copy(configured = false, verified = false, state = ProviderAvailabilityState.UNKNOWN)
        FileQuotaLedger(file, listOf(without)).put(without)
        val with = without.copy(configured = true, verified = true, state = ProviderAvailabilityState.READY)
        val row = FileQuotaLedger(file, listOf(with)).get("cohere")!!
        assertTrue(row.configured)
        assertEquals(ProviderAvailabilityState.READY, row.state)
    }

    @Test
    fun `a service with a key is not named as someone who answers`() {
        val service = ProviderOnboardingService(Files.createTempDirectory("provider-service"), mapOf("GITHUB_TOKEN" to secret), hasAnswered = { false })
        assertTrue("cascade_candidates=none" in service.renderLaunchSummary(), service.renderLaunchSummary())
        assertTrue("export GROQ_API_KEY" in service.renderLaunchSummary())
        assertEquals(emptySet(), service.answeringProviderIds())
    }

    @Test
    fun `a key given for one folder stays in that folder`() {
        val root = Files.createTempDirectory("provider-pinned")
        val home = AtroposConfig.configRoot().resolve("config.json")
        val before = if (Files.exists(home)) Files.readString(home) else null
        ProviderOnboardingService(root, emptyMap()).connectToVault("cohere", secret)
        assertEquals(before, if (Files.exists(home)) Files.readString(home) else null)
        val holding = root.toFile().walkTopDown().filter { it.isFile && secret in it.readText() }.map { it.toPath() }.toList()
        assertTrue(holding.isNotEmpty())
        holding.forEach { assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(it)), "$it") }
        val again = ProviderOnboardingService(root, emptyMap(), hasAnswered = { false })
        assertTrue("cohere" in again.refresh().filter { it.health == CheapProviderHealth.HEALTHY }.map { it.providerId })
        val elsewhere = ProviderOnboardingService(Files.createTempDirectory("provider-elsewhere"), emptyMap(), hasAnswered = { false })
        assertEquals(emptySet(), elsewhere.answeringProviderIds())
    }

    private fun resolver(environment: Map<String, String>) =
        ProviderConfigurationResolver(
            AtroposConfig(ApiKeys("", "", "", ""), LakehouseConfig("lakehouse", "lakehouse/vector.db"), RuntimeConfig("groq", 0.2)),
            environment,
            MapSecretSource(emptyMap())
        )
}

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.provider.adapter

import atropos.core.paid.EmergencyPaidGate
import atropos.core.provider.ApiCapability
import atropos.core.provider.FileQuotaLedger
import atropos.core.provider.NormalizedProviderFailureType
import atropos.core.provider.ProviderActivationService
import atropos.core.provider.ProviderActivationState
import atropos.core.provider.ProviderActivationStore
import atropos.core.provider.ProviderCallResult
import atropos.core.provider.ProviderTask
import atropos.core.provider.ProviderTaskKind
import atropos.core.provider.StaticProviderDescriptorRegistry
import atropos.core.security.MapSecretSource
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs

@Charter(
    id = "CH-local-answer-01",
    guards = ["SD12-AF-02"],
    statement = "If a text is handed on as the answer of a provider, then that provider was asked and gave it.",
    hit = "The model on this device is really asked, its failure is a failure, and a provider nobody could ask answers nothing.",
    miss = "A sentence of the program itself is taken for the answer of a model, or a provider that was never asked is called ready.",
    reviewBy = "2027-06-23"
)
class LocalAnswerTest {
    private val registry = StaticProviderDescriptorRegistry()
    private val task = ProviderTask(ProviderTaskKind.CHAT_PROMPT, ApiCapability.CHAT, "hello")

    private fun local(ask: (String, String) -> String) = LocalKernelAdapter(registry.getById("ollama")!!, ask)

    @Test
    fun `a live request reaches the model on this device`() {
        val asked = mutableListOf<String>()
        val result = local { prompt, context -> asked += "$prompt|$context"; "OK from the model" }
            .complete(AdapterRequest(task, "Reply with OK", context = "short", dryRun = false, liveNetworkAllowed = false))
        assertEquals("OK from the model", assertIs<ProviderCallResult.Success>(result).content)
        assertEquals(listOf("Reply with OK|short"), asked)
    }

    @Test
    fun `a model that is not running is a failure`() {
        val result = local { _, _ -> throw IllegalStateException("Connection refused") }
            .complete(AdapterRequest(task, "Reply with OK", dryRun = false))
        assertEquals(NormalizedProviderFailureType.UNAVAILABLE, assertIs<ProviderCallResult.Failure>(result).failure.type)
    }

    @Test
    fun `a trial asks nobody and says so`() {
        val result = local { _, _ -> throw AssertionError("asked") }.complete(AdapterRequest(task, "x", dryRun = true))
        assertContains(assertIs<ProviderCallResult.LocalOnly>(result).content, "not asked")
    }

    @Test
    fun `a service without its key answers nothing and is not called ready`() {
        val root = Files.createTempDirectory("local-answer")
        val adapters = StaticProviderAdapterRegistry(registry, emptyMap())
        val prompt = "store this in the database"
        val adapter = adapters.getByProviderId("pinecone")!!
        val request = AdapterRequest(ProviderTask(ProviderTaskKind.DATABASE_STATE, ApiCapability.VECTOR_DB, prompt), prompt, dryRun = false)
        assertIs<ProviderCallResult.LocalOnly>(adapter.complete(request))
        val unasked = object : ProviderAdapter by adapter {
            override fun complete(request: AdapterRequest): ProviderCallResult = ProviderCallResult.LocalOnly(request.task, "not configured")
        }
        assertEquals("not configured", assertFailsWith<IllegalStateException> { ProviderAdapterAiBridge(unasked).complete(prompt) }.message)

        val record = ProviderActivationService(
            registry = registry,
            adapterRegistry = adapters,
            secretSource = MapSecretSource(emptyMap()),
            quotaLedger = FileQuotaLedger(root.resolve("quota.tsv").toFile(), FileQuotaLedger.seedFromDescriptors(registry)),
            store = ProviderActivationStore(root.resolve("activation")),
            paidGate = EmergencyPaidGate(root.resolve("paid").toFile()),
            ollamaProbe = { false },
            environment = mapOf("ATROPOS_LIVE_PROVIDER_TESTS" to "1")
        ).liveTest("pinecone")
        assertFalse(record.state in setOf(ProviderActivationState.READY, ProviderActivationState.VERIFIED), record.state.name)
        assertFalse(record.inferenceVerified)
    }
}

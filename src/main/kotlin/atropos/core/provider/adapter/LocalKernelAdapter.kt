package atropos.core.provider.adapter

import atropos.core.OllamaProvider
import atropos.core.provider.ProviderCallResult
import atropos.core.provider.ProviderDescriptor
import atropos.core.provider.ProviderErrorNormalizer
import atropos.core.provider.ProviderUsage

/**
 * The model on this device. It needs no network, so a live request really asks it. It used to answer
 * every request with "local adapter ready", which the test of a provider then showed as a success.
 */
internal class LocalKernelAdapter(
    descriptor: ProviderDescriptor,
    private val ask: (prompt: String, context: String) -> String = { prompt, context -> OllamaProvider().complete(prompt, context) }
) : BaseKernelAdapter(
    descriptor = descriptor,
    transportImplemented = true,
    defaultModel = "local-toolchain",
    modelIds = listOf("local-toolchain")
), ChatProviderAdapter, CodeProviderAdapter, StorageProviderAdapter, EdgeExecutionAdapter {
    override fun implemented(): Boolean = true

    override fun complete(request: AdapterRequest): ProviderCallResult {
        if (request.dryRun) return ProviderCallResult.LocalOnly(request.task, "trial only: the local model was not asked")
        val started = System.nanoTime()
        return try {
            val answer = ask(request.prompt, request.context)
            ProviderCallResult.Success(
                providerId = descriptor.id,
                content = answer,
                usage = ProviderUsage(latencyMs = (System.nanoTime() - started) / 1_000_000)
            )
        } catch (failure: Exception) {
            ProviderCallResult.Failure(ProviderErrorNormalizer().normalize(descriptor.id, failure))
        }
    }
}

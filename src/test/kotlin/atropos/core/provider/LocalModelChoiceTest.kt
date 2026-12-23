/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.provider

import atropos.core.verification.charter.Charter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@Charter(
    id = "CH-local-model-01",
    guards = ["SD12-AF-02"],
    statement = "If the owner names a local model that is installed, then that model is asked.",
    hit = "The named model is asked, and without a name the best installed one is.",
    miss = "Another model is asked although the named one is installed.",
    reviewBy = "2027-06-23"
)
class LocalModelChoiceTest {
    private val installed = listOf("llama3.2:latest", "qwen2.5-coder:3b", "nomic-embed-text:latest")

    @Test
    fun `the model the owner named is asked`() {
        assertEquals("llama3.2:latest", ModelDiscoveryEngine.localModel(installed, "llama3.2:latest"))
        assertEquals("llama3.2:latest", ModelDiscoveryEngine.localModel(installed, " llama3.2 "))
    }

    @Test
    fun `without an installed name the best one for code is asked`() {
        assertEquals("qwen2.5-coder:3b", ModelDiscoveryEngine.localModel(installed, null))
        assertEquals("qwen2.5-coder:3b", ModelDiscoveryEngine.localModel(installed, "mistral"))
    }

    @Test
    fun `with nothing installed there is only the name`() {
        assertEquals("mistral", ModelDiscoveryEngine.localModel(emptyList(), "mistral"))
        assertNull(ModelDiscoveryEngine.localModel(emptyList(), null))
    }
}

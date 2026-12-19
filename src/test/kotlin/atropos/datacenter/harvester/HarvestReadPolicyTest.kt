/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.datacenter.harvester

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HarvestReadPolicyTest {
    @Test
    fun `public repositories may be read without consent`() {
        assertTrue(HarvestReadPolicy().mayRead("pallets/flask"))
    }

    @Test
    fun `denylisted and malformed identifiers are never read`() {
        val policy = HarvestReadPolicy(denylist = setOf("godotengine/godot"))
        for (repo in listOf("GodotEngine/Godot", "", "/", "../x", "owner/..", "a/b/c", " owner/repo")) {
            assertFalse(policy.mayRead(repo), "'$repo'")
        }
    }
}

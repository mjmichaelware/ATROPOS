/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.dloi

import atropos.core.verification.charter.Charter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@Charter(
    id = "CH-dloi-metadata-01",
    guards = ["SD12-RP-06"],
    statement = "If the DLOI indexer registers a lakehouse document, then the metadata registry must return it by id and by hash and must hold no spec document of its own.",
    hit = "Registered metadata is found by id and by hash, and the registry exposes no hard-coded spec inventory.",
    miss = "The registry ships a list of spec documents, maps spec coordinates to them, or loses a registered entry.",
    reviewBy = "2027-06-20"
)
class SourceDocumentRegistryTest {

    @Test
    fun `register and retrieve document metadata`() {
        SourceDocumentRegistry.register("ID1", "Doc 1", "v1", "hash1", 100L)
        val byId = SourceDocumentRegistry.getById("ID1")
        assertNotNull(byId)
        assertEquals("Doc 1", byId.name)
        
        val byHash = SourceDocumentRegistry.getByHash("hash1")
        assertNotNull(byHash)
        assertEquals("ID1", byHash.id)
    }

    @Test
    fun `the registry exposes no spec inventory`() {
        val names = SourceDocumentRegistry::class.java.declaredMethods.map { it.name }.toSet()
        assertTrue("getDocuments" !in names && "findCoordinate" !in names, names.toString())
        assertNull(SourceDocumentRegistry.getById("SD1"))
    }
}

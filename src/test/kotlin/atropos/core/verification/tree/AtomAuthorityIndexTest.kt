package atropos.core.verification.tree

import atropos.core.verification.charter.Charter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

@Charter(
    id = "CH-authority-index-01",
    guards = ["SD12-TT-08"],
    statement = "If a file, atom ID, alias, superseded ID, symbol or law is looked up, then exactly one authority record must answer, with its place in the purpose tree, and any attempt to make one key answer for two records must be refused.",
    hit = "Every key kind resolves to the single record that registered it, a file resolves to its owning purpose node with its tree path, and a conflicting registration throws.",
    miss = "A key resolves to the wrong record or to none, or a renamed ID silently creates a second authority.",
    reviewBy = "2027-06-19"
)
class AtomAuthorityIndexTest {
    private val tree = VerificationTree.parse(
        """{"scope":["src/main/kotlin/**/*.kt"],"root":{"id":"V","level":"VISION","title":"vision","statement":"If a, then b.","owns":[],
        "children":[{"id":"P1","level":"PILLAR","title":"pillar","statement":"If c, then d.","owns":[],
        "children":[{"id":"P1.C1","level":"CAPABILITY","title":"verify","statement":"If e, then f.","owns":["src/main/kotlin/v/**"],"children":[]}]}]}}"""
    )

    private fun index() = AtomAuthorityIndex(tree, null) { id -> if (id == "SD7-T1-070") listOf("P3.C2") else emptyList() }.apply {
        register(AuthorityRecord("SD7-T1-070", AuthorityKind.ATOM, "prompt artifact root", "P1.C1",
            aliases = setOf("prompt-root"), supersedes = setOf("SD7-T1-007"),
            paths = setOf("src/main/kotlin/v/PromptRoot.kt"), symbols = setOf("PromptArtifactRoot")))
        register(AuthorityRecord("INV-012", AuthorityKind.LAW, "no self approval", null))
    }

    @Test
    fun `every key kind resolves to the one record with its tree path and babysitters`() {
        val idx = index()
        for (key in listOf("SD7-T1-070", "prompt-root", "SD7-T1-007", "src/main/kotlin/v/PromptRoot.kt", "PromptArtifactRoot")) {
            val hit = idx.lookup(key) ?: error("no hit for " + key)
            assertEquals("SD7-T1-070", hit.record.id, key)
            assertEquals(listOf("V", "P1", "P1.C1"), hit.treePath, key)
            assertEquals(listOf("P3.C2"), hit.babysitters, key)
        }
        assertEquals(AuthorityKind.LAW, idx.lookup("INV-012")?.record?.kind)
        assertNull(idx.lookup("SD7-T1-999"))
    }

    @Test
    fun `a key already owned by another record is refused`() {
        val idx = index()
        assertFailsWith<IllegalArgumentException> {
            idx.register(AuthorityRecord("SD7-T1-071", AuthorityKind.ATOM, "other", null, aliases = setOf("prompt-root")))
        }
        assertFailsWith<IllegalArgumentException> {
            idx.register(AuthorityRecord("SD7-T1-072", AuthorityKind.ATOM, "renamed", null, supersedes = setOf("SD7-T1-007")))
        }
        assertEquals(2, idx.size())
    }

    @Test
    fun `re-registering the same id with different content is refused but identical is idempotent`() {
        val idx = index()
        idx.register(AuthorityRecord("INV-012", AuthorityKind.LAW, "no self approval", null))
        assertFailsWith<IllegalArgumentException> {
            idx.register(AuthorityRecord("INV-012", AuthorityKind.LAW, "changed text", null))
        }
        assertEquals(2, idx.size())
    }
}

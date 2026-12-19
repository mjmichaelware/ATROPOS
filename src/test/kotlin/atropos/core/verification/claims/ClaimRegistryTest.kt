package atropos.core.verification.claims

import atropos.core.verification.charter.Charter
import atropos.core.verification.tree.TreeLevel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-prose-claims-01",
    guards = ["SD12-TT-05"],
    statement = "If a prose claim is registered, then every glossary term must resolve to a real code symbol, a link confirmed by its own proposer must be refused, and a claim without confirmed links or a behavioural check must be reported as open work.",
    hit = "Unresolved symbols, bad ids, duplicate ids and self-confirmed links are blocking defects; unconfirmed links and missing checks are reported but not blocking; each claim becomes one LAW node.",
    miss = "A claim whose glossary names a symbol that does not exist passes, a self-confirmed link counts as confirmed, or an unchecked claim is silently treated as done.",
    reviewBy = "2027-06-19"
)
class ClaimRegistryTest {
    private fun json(confirmedBy: String?, check: String?, symbol: String = "a.b.Real", id: String = "MD-C-001") = """
        {"claims":[{"id":"$id","document":"Mathematical Dual","statement":"If x, then y.",
          "glossary":{"x":"$symbol"},
          "links":[{"target":"src/main/kotlin/a/b/Real.kt","evidence":"DEFINES_GLOSSARY_SYMBOL","proposedBy":"builder"${if (confirmedBy == null) "" else ",\"confirmedBy\":\"$confirmedBy\""}}]
          ${if (check == null) "" else ",\"check\":\"$check\""}}]}
    """.trimIndent()

    private val known = { s: String -> s == "a.b.Real" }

    @Test
    fun `confirmed claim with a check and real symbols has no defects`() {
        val reg = ClaimRegistry.parse(json("auditor", "a.b.RealTest"))
        assertEquals(emptyList(), reg.defects(known))
        assertEquals(listOf("src/main/kotlin/a/b/Real.kt"), reg.governed("MD-C-001"))
    }

    @Test
    fun `self confirmed link is blocking and does not count as governed`() {
        val reg = ClaimRegistry.parse(json("builder", "a.b.RealTest"))
        val defects = reg.defects(known)
        assertTrue(defects.any { it.kind == ClaimDefectKind.SELF_CONFIRMED && it.blocking })
        assertEquals(emptyList(), reg.governed("MD-C-001"))
    }

    @Test
    fun `unresolved glossary symbol and bad id are blocking`() {
        val defects = ClaimRegistry.parse(json("auditor", "t", symbol = "a.b.Ghost", id = "md-1")).defects(known)
        assertTrue(defects.any { it.kind == ClaimDefectKind.UNRESOLVED_SYMBOL && it.blocking })
        assertTrue(defects.any { it.kind == ClaimDefectKind.BAD_ID && it.blocking })
    }

    @Test
    fun `unconfirmed link and missing check are open work not blocking`() {
        val defects = ClaimRegistry.parse(json(null, null)).defects(known)
        assertEquals(setOf(ClaimDefectKind.UNCONFIRMED_LINK, ClaimDefectKind.NO_CHECK), defects.map { it.kind }.toSet())
        assertFalse(defects.any { it.blocking })
    }

    @Test
    fun `each claim becomes one LAW node`() {
        val nodes = ClaimRegistry.parse(json(null, null)).lawNodes()
        assertEquals(listOf("MD-C-001"), nodes.map { it.id })
        assertEquals(TreeLevel.LAW, nodes.single().level)
    }

    @Test
    fun `the shipped registry parses and every claim id is well formed`() {
        val shipped = ClaimRegistry.load(java.nio.file.Paths.get("").toAbsolutePath())
        assertTrue(shipped.claims.isNotEmpty())
        assertFalse(shipped.defects { true }.any { it.kind == ClaimDefectKind.BAD_ID || it.kind == ClaimDefectKind.DUPLICATE_ID })
    }
}

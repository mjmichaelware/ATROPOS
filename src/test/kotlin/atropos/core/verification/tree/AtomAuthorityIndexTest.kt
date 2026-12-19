package atropos.core.verification.tree

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-authority-index-01",
    guards = ["SD12-TT-08"],
    statement = "If a file, atom ID, alias, superseded ID, symbol or law is looked up, then exactly one authority record must answer, with its place in the purpose tree, and any attempt to make one key answer for two records must be refused.",
    hit = "Every key kind resolves to the single record that registered it, a file resolves to its owning purpose node with its tree path, and a conflicting registration throws.",
    miss = "A key resolves to the wrong record or to none, or a renamed ID silently creates a second authority.",
    reviewBy = "2027-06-19"
)
class AtomAuthorityIndexTest {
}

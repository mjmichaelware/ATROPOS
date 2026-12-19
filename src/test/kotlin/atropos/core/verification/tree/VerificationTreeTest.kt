package atropos.core.verification.tree

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-purpose-tree-01",
    guards = ["SD12-TT-04"],
    statement = "If the purpose tree is loaded, then a node with more than five children, an overseer of more than 150 nodes, a file-named node or a non if-then charter must be reported, every in-scope file must resolve to exactly one owner, and a parent must not be evaluable until every descendant is green.",
    hit = "Span and naming violations are reported, unowned and contested files are listed, and a parent with a red descendant is not evaluable.",
    miss = "A violating tree passes, an unowned file goes unreported, or a parent is evaluable while a child is red.",
    reviewBy = "2027-06-19"
)
class VerificationTreeTest {
}

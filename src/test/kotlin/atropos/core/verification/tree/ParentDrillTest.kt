package atropos.core.verification.tree

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-parent-drill-01",
    guards = ["SD12-TT-06"],
    statement = "If a node has children, then it must list duties that assign every clause of its charter to a child and cover every child, and it may pass only when its assembled drill accepts the recorded inputs and rejects the same inputs with the injected fault.",
    hit = "A parent with missing, foreign or uncovered duties fails coverage; a drill that misses its fault, or whose concurrent assemblies disagree, keeps the parent red; the P3 drill accepts the recorded runs and catches the fake success.",
    miss = "A parent passes with a child that carries no duty, a drill that cannot tell a fake success from a real one counts as ready, or a parent is evaluated while a child is red.",
    reviewBy = "2027-06-19"
)
class ParentDrillTest {
}

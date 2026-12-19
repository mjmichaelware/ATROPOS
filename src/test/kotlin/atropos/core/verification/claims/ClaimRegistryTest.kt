package atropos.core.verification.claims

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-prose-claims-01",
    guards = ["SD12-TT-05"],
    statement = "If a prose claim is registered, then every glossary term must resolve to a real code symbol, a link confirmed by its own proposer must be refused, and a claim without confirmed links or a behavioural check must be reported as open work.",
    hit = "Unresolved symbols, bad ids, duplicate ids and self-confirmed links are blocking defects; unconfirmed links and missing checks are reported but not blocking; each claim becomes one LAW node.",
    miss = "A claim whose glossary names a symbol that does not exist passes, a self-confirmed link counts as confirmed, or an unchecked claim is silently treated as done.",
    reviewBy = "2027-06-19"
)
class ClaimRegistryTest {
}

// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.claims

/** How a candidate link between a claim and code was found. Keyword matching is not a kind on purpose. */
enum class LinkEvidence { DEFINES_GLOSSARY_SYMBOL, CALLS_GLOSSARY_SYMBOL }

/** A link from a claim to an atom ID or a production file, proposed by one role and confirmed by another. */
data class ClaimLink(
    val target: String,
    val evidence: LinkEvidence,
    val proposedBy: String,
    val confirmedBy: String? = null
) {
    val confirmed: Boolean get() = confirmedBy != null && confirmedBy != proposedBy
}

/**
 * SD12-TT-05. One formula or requirement taken from a prose document (Mathematical Dual,
 * hierarchy research, Phase 20 laws). [glossary] maps every variable or term in [statement]
 * to a fully qualified code symbol; [check] names the behavioural check that runs the governed
 * pipeline on worked examples. The prose itself stays in the private spec store; only this
 * record ships.
 */
data class ProseClaim(
    val id: String,
    val document: String,
    val statement: String,
    val glossary: Map<String, String>,
    val links: List<ClaimLink>,
    val check: String?
)

enum class ClaimDefectKind {
    BAD_ID, EMPTY_GLOSSARY, UNRESOLVED_SYMBOL, SELF_CONFIRMED, UNCONFIRMED_LINK, NO_LINKS, NO_CHECK, DUPLICATE_ID
}

data class ClaimDefect(val claimId: String, val kind: ClaimDefectKind, val detail: String) {
    /** Unconfirmed links and missing checks are open work; the rest are forbidden states. */
    val blocking: Boolean get() = kind !in setOf(ClaimDefectKind.UNCONFIRMED_LINK, ClaimDefectKind.NO_CHECK, ClaimDefectKind.NO_LINKS)
}

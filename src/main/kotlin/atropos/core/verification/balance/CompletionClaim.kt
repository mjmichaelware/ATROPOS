// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.balance

/**
 * SD12-AF-07. A claim that [atomId] is done. Like a bookkeeping entry it names its counterparts:
 * the [commit] that did the work, the [territory] the work was allowed to touch, the [namedSymbols]
 * the atom says must exist in real code, and the [checkIds] that were red before and green after.
 */
data class CompletionClaim(
    val atomId: String,
    val commit: String,
    val territory: List<String>,
    val namedSymbols: List<String>,
    val checkIds: List<String>,
    val claimant: String
) {
    init {
        require(atomId.isNotBlank()) { "a claim names the atom it closes" }
        require(claimant.isNotBlank()) { "a claim names who makes it" }
    }
}

/** The result of balancing a claim. Every [missing] entry is a counterpart the claim lacks. */
data class ClaimBalance(val claim: CompletionClaim, val missing: List<String>) {
    val balanced: Boolean get() = missing.isEmpty()
}

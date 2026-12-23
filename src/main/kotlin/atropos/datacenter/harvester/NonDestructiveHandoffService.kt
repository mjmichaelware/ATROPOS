package atropos.datacenter.harvester

/**
 * Words a solved issue as a proposal to its maintainers: what it changes, and who made it.
 *
 * It only writes the text. Posting goes through the owner's own machine account and the paced queue
 * of SD12-HV-05, which do not exist yet, so nothing here claims that a proposal was sent.
 */
class NonDestructiveHandoffService {
    /** The proposal, or null while there is no verified patch to propose. */
    fun generatePrBody(issue: IssueRecord, triage: TriageResult): String? {
        if (!triage.success || triage.generatedPatchDiff.isBlank()) return null
        return buildString {
            appendLine("Resolves #${issue.issueId}: ${issue.title}")
            appendLine()
            appendLine("```diff")
            appendLine(triage.generatedPatchDiff.trimEnd('\n'))
            appendLine("```")
            appendLine()
            appendLine(DISCLOSURE)
        }
    }

    companion object {
        /** Honest, modest disclosure on every proposal; no marketing, no incentive text. */
        const val DISCLOSURE = "_Proposed by ATROPOS, an autonomous coding engine. If this is not useful, please close it; no reply needed._"
    }
}

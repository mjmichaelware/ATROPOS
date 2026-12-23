/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.provider

import atropos.core.supremacy.ContextBudgetEngine

data class CritiquePacket(
    val issueId: String,
    val originalSnippet: String,
    val proposedDiff: String,
    val compressedContext: String
)

data class CritiqueVerdict(
    val approved: Boolean,
    val cosmeticOverEdit: Boolean,
    val riskScore: Double,
    val critiqueNotes: String,
    val reviewerProviderId: String
)

data class ReviewAnswer(val approved: Boolean, val notes: String)

/** Asks a provider to judge a patch. Null means it gave no usable answer, which is not an approval. */
fun interface PatchReviewer {
    fun review(packet: CritiquePacket, reviewerProviderId: String): ReviewAnswer?
}

/**
 * Has a patch judged by a provider other than the one that wrote it.
 *
 * Counting lines can show that a patch is mostly comments or far too large, so it may refuse one.
 * It cannot show that a patch is right, so it never approves: that takes a [PatchReviewer].
 */
class CrossProviderCritiqueEngine(
    private val reviewer: PatchReviewer? = null,
    private val budgetEngine: ContextBudgetEngine = ContextBudgetEngine(tokenCeiling = 8_000)
) {
    fun prepareDensePacket(issueId: String, context: Map<String, String>, proposedDiff: String): CritiquePacket {
        val allocated = budgetEngine.filterAndAllocate(
            taskPrompt = proposedDiff.take(2000),
            candidates = context
        )
        val compressed = buildString {
            for (chunk in allocated.selectedChunks) {
                append("--- FILE: ${chunk.path} (Entropy: ${"%.2f".format(chunk.shannonEntropy)}) ---\n")
                append(chunk.content.take(4000))
                append("\n")
            }
        }
        val firstHunk = proposedDiff.lines()
            .dropWhile { !it.startsWith("@@") }
            .take(20)
            .joinToString("\n")

        return CritiquePacket(
            issueId = issueId,
            originalSnippet = firstHunk,
            proposedDiff = proposedDiff,
            compressedContext = compressed.take(32_000)
        )
    }

    fun dispatchAudit(packet: CritiquePacket, auditorProviderId: String, authorProviderId: String): CritiqueVerdict {
        val diffLines = packet.proposedDiff.lines()
        val addedLines = diffLines.filter { it.startsWith("+") && !it.startsWith("+++") }
        val removedLines = diffLines.filter { it.startsWith("-") && !it.startsWith("---") }

        var cosmeticCount = 0
        for (add in addedLines) {
            val content = add.removePrefix("+").trim()
            if (content.isEmpty() || content.startsWith("//") || content.startsWith("#") || content.startsWith("/*")) {
                cosmeticCount++
            }
        }

        val totalChanges = addedLines.size + removedLines.size
        val cosmeticRatio = if (totalChanges > 0) cosmeticCount.toDouble() / totalChanges else 0.0
        val cosmeticOverEdit = cosmeticRatio > 0.45 && totalChanges > 15
        
        // High risk if touching more than 100 lines for a single bug fix without explicit tests
        val volumeRisk = (totalChanges / 150.0).coerceIn(0.0, 0.5)
        val cosmeticRisk = if (cosmeticOverEdit) 0.4 else 0.0
        val baseRisk = 0.1
        val riskScore = (baseRisk + volumeRisk + cosmeticRisk).coerceIn(0.0, 1.0)
        val refusal = when {
            totalChanges == 0 -> "the patch changes nothing"
            cosmeticOverEdit -> "excessive cosmetic/comment delta ($cosmeticCount/$totalChanges lines)"
            riskScore > 0.70 -> "elevated regression risk score ($riskScore > 0.70)"
            auditorProviderId == authorProviderId -> "$auditorProviderId wrote this patch and may not judge it"
            reviewer == null -> "no reviewer is connected"
            else -> null
        }
        val answer = if (refusal == null) reviewer?.review(packet, auditorProviderId) else null
        val approved = answer?.approved == true
        val notes = when {
            refusal != null -> "REJECTED: $refusal"
            answer == null -> "REJECTED: $auditorProviderId gave no usable answer"
            else -> "${if (approved) "APPROVED" else "REJECTED"} by $auditorProviderId: ${answer.notes}"
        }

        return CritiqueVerdict(
            approved = approved,
            cosmeticOverEdit = cosmeticOverEdit,
            riskScore = riskScore,
            critiqueNotes = notes,
            reviewerProviderId = auditorProviderId
        )
    }

    /**
     * Drops trailing blanks from the lines a patch adds. Context and removed lines must match the
     * file byte for byte, and a line of the file that is only a blank is still a line, so those stay.
     */
    fun filterStrictMinimalPatch(rawDiff: String): String =
        rawDiff.split("\n").joinToString("\n") { line ->
            if (line.startsWith("+") && !line.startsWith("+++")) line.trimEnd(' ', '\t') else line
        }
}

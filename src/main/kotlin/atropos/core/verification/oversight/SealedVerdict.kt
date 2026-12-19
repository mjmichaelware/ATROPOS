// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.oversight

import atropos.datacenter.managers.ManagerQuorumVoter
import atropos.datacenter.managers.ManagerVote
import java.security.MessageDigest

/** One overseer's judgement of a node's real scenario against the overseer's own charter. */
data class Verdict(val overseer: String, val node: String, val passed: Boolean, val charterId: String?, val reason: String)

/** A verdict fingerprinted before any other is revealed; [salt] stops guessing the content from the seal. */
class SealedVerdict private constructor(val seal: String, private val verdict: Verdict, private val salt: String) {
    fun open(expectedSeal: String): Verdict {
        check(expectedSeal == seal && fingerprint(verdict, salt) == seal) { "verdict from ${verdict.overseer} does not match its seal" }
        return verdict
    }

    companion object {
        fun seal(verdict: Verdict, salt: String): SealedVerdict = SealedVerdict(fingerprint(verdict, salt), verdict, salt)

        fun fingerprint(v: Verdict, salt: String): String = MessageDigest.getInstance("SHA-256")
            .digest("${v.overseer}|${v.node}|${v.passed}|${v.charterId}|${v.reason}|$salt".toByteArray())
            .joinToString("") { "%02x".format(it) }
    }
}

/** Outcome of a panel: final decision, whether a third overseer was needed, and any uncharted findings. */
data class PanelOutcome(val node: String, val passed: Boolean, val verdicts: List<Verdict>, val thirdDrawn: Boolean,
                        val uncharted: List<UnchartedFinding>)

/**
 * SD12-TT-09. Collects sealed verdicts and opens them only when every seat has submitted, so
 * no overseer can see another's verdict first. Two agreeing verdicts decide; disagreement
 * brings in a third. Decisions reuse [ManagerQuorumVoter]. A failure that cites no charter is
 * not counted and not discarded: it becomes an [UnchartedFinding] for review.
 */
class VerdictPanel(private val node: String, private val voter: ManagerQuorumVoter = ManagerQuorumVoter(requiredApprovals = 2)) {
    private val sealed = linkedMapOf<String, SealedVerdict>()

    fun submit(overseer: String, sealedVerdict: SealedVerdict) {
        require(overseer !in sealed) { "$overseer already submitted a verdict" }
        sealed[overseer] = sealedVerdict
    }

    fun decide(seats: Int, drawThird: () -> Pair<String, SealedVerdict>?): PanelOutcome {
        check(sealed.size >= seats) { "verdicts stay sealed until all $seats seats have submitted" }
        var opened = sealed.values.map { it.open(it.seal) }
        var third = false
        if (opened.any { it.passed } && opened.any { !it.passed }) {
            drawThird()?.let { (who, verdict) -> submit(who, verdict); third = true }
            opened = sealed.values.map { it.open(it.seal) }
        }
        val uncharted = opened.filter { !it.passed && it.charterId.isNullOrBlank() }.map { UnchartedFinding.from(it) }
        val counted = opened.filterNot { !it.passed && it.charterId.isNullOrBlank() }
        val quorum = voter.evaluateQuorum(counted.map {
            ManagerVote(it.overseer, if (it.passed) ManagerVote.Decision.APPROVE else ManagerVote.Decision.REJECT, 1.0, it.reason)
        })
        val passed = if (third) counted.count { it.passed } * 2 > counted.size else quorum.passed
        return PanelOutcome(node, passed && uncharted.isEmpty(), opened, third, uncharted)
    }
}

// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification

/**
 * SD12-TT-11. One approval of a check, charter or atom.
 *
 * [watchedBuild] is true when the approver observed or took part in building the subject;
 * familiarity hides mistakes, so such an approver may not sign. An approval must either name at
 * least one risk in [risksNamed] or complete the checklist that shows none was found.
 */
data class SignOff(
    val subject: String,
    val author: String,
    val authorRole: String,
    val approver: String,
    val approverRole: String,
    val watchedBuild: Boolean,
    val approved: Boolean,
    val risksNamed: List<String> = emptyList(),
    val noRiskChecklistComplete: Boolean = false
)

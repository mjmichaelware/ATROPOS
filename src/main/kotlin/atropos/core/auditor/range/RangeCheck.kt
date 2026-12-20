// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.auditor.range

/** A finding from a range check; [title] matches the CI gate's check title for the same rule. */
data class RangeFinding(val title: String, val path: String, val error: Boolean, val message: String) {
    /** The key both sides compare: only errors decide agreement. */
    val key: String get() = "$title|$path"
}

/**
 * SD12-AF-08. One rule of the anti-faking gate, run inside the engine. [gateModule] names the
 * Python module it mirrors in scripts/ci/anti_fake; the agreement step compares the two.
 */
interface RangeCheck {
    val gateModule: String
    fun check(diff: RangeDiff): List<RangeFinding>
}

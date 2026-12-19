// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.charter

/**
 * SD12-TT-02. The stated goal of a test, written before the test body.
 *
 * A test can only separate what serves the architecture from what works against it if the
 * goal is written down first. Every test class or test function carries one charter:
 *
 * - [id]: stable charter ID, for example `CH-harvester-consent-01`.
 * - [guards]: the atom, law or invariant IDs this test protects (for example `SD12-HV-07`, `INV-012`).
 * - [statement]: one if-then sentence: "If X, then Y must hold."
 * - [hit]: what counts as the goal being met.
 * - [miss]: what counts as the goal being missed; the miss-the-mark drill (SD12-TT-07) plants this.
 * - [reviewBy]: ISO date by which the charter must be reviewed again.
 *
 * Retention is BINARY: charters are read from source by [CharterRegistry], so the same audit
 * works on any project ATROPOS builds, not only on itself.
 */
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.BINARY)
annotation class Charter(
    val id: String,
    val guards: Array<String>,
    val statement: String,
    val hit: String,
    val miss: String,
    val reviewBy: String = ""
)

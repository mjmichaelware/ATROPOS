// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.auditor.range

/** Mirrors loc_limits.py: 350 soft cap, 500 hard cap, ratchet so legacy files never block unrelated work. */
object LocLimitsCheck : RangeCheck {
    override val gateModule = "loc_limits"
    const val SOFT_CAP = 350
    const val HARD_CAP = 500

    override fun check(diff: RangeDiff): List<RangeFinding> = diff.files.filter { RangeDiff.isCode(it.path) }.mapNotNull { f ->
        val after = diff.lineCount(diff.head, f.path) ?: return@mapNotNull null
        if (after <= SOFT_CAP) return@mapNotNull null
        val before = if (f.status != 'A') diff.lineCount(diff.base, f.path) else null
        when {
            after > HARD_CAP && (before == null || before <= HARD_CAP || after > before) ->
                RangeFinding("loc-hard-cap", f.path, true, "$after lines exceeds the $HARD_CAP-line hard cap; split it into decoupled files")
            after > HARD_CAP -> RangeFinding("loc-hard-cap", f.path, false, "legacy file at $after lines is over the $HARD_CAP-line hard cap")
            else -> RangeFinding("loc-soft-cap", f.path, false, "$after lines exceeds the $SOFT_CAP-line soft cap")
        }
    }
}

/** Mirrors placeholders.py: no placeholder implementations added to production code. */
object PlaceholderCheck : RangeCheck {
    override val gateModule = "placeholders"
    private const val SELF = "scripts/ci/anti_fake/"
    private val PLACEHOLDER = Regex(
        """\bTODO\((?:\)|")|\bNotImplementedError\b|\bNotImplementedException\b|\bunimplemented!\(|\btodo!\(""" +
            """|UnsupportedOperationException\(\s*"(?i:not (yet )?implemented)""" +
            """|\breturn\s+(?i:true|false|null|none|0)\s*;?\s*(//|#)\s*(?i:stub|todo|placeholder|fake)"""
    )

    override fun check(diff: RangeDiff): List<RangeFinding> = diff.files
        .filter { RangeDiff.isCode(it.path) && !RangeDiff.isTest(it.path) && !it.path.startsWith(SELF) }
        .mapNotNull { f ->
            val hits = diff.addedLines(f.path).filter { PLACEHOLDER.containsMatchIn(it) }
            if (hits.isEmpty()) null
            else RangeFinding("placeholder-code", f.path, true, "${hits.size} placeholder line(s) added to production code, e.g. `${hits[0].trim().take(80)}`")
        }
}

/** Mirrors comment_only_atoms.py: atom IDs added only in comments, with no code, are refused. */
object CommentOnlyAtomCheck : RangeCheck {
    override val gateModule = "comment_only_atoms"
    private val ATOM_ID = Regex(
        """\b(?:SD\d+|B-SUP|B|DC|SB|HOE|INV|ST|P20|SG|HIA|PF|DG|OD|RC|NS|TEL|CONV)-[A-Z0-9]+(?:-[A-Z0-9]+)*\b|\bAtom\s+\d+\.\d+\b"""
    )
    private val COMMENT = Regex("""^\s*(//|/\*|\*|\*/|#|<!--|--|""" + "\"\"\"" + """|''')""")

    override fun check(diff: RangeDiff): List<RangeFinding> = diff.files.filter { RangeDiff.isCode(it.path) }.mapNotNull { f ->
        val added = diff.addedLines(f.path)
        if (added.isEmpty() || !added.all { it.isBlank() || COMMENT.containsMatchIn(it) }) return@mapNotNull null
        val ids = added.flatMap { l -> ATOM_ID.findAll(l).map { it.value } }.toSortedSet()
        if (ids.isEmpty()) null
        else RangeFinding("comment-only-atom", f.path, true, "atom ID(s) ${ids.take(5).joinToString(", ")} added only in comments with no code change")
    }
}

/** Mirrors test_frameworks.py: JUnit 5 imports in tests break the whole suite. */
object TestFrameworkCheck : RangeCheck {
    override val gateModule = "test_frameworks"
    private val FOREIGN = Regex("""^\s*import\s+org\.junit\.jupiter\.""")
    private val TEST_ROOTS = listOf("src/test/", "core/src/commonTest/", "core/src/jvmTest/")

    override fun check(diff: RangeDiff): List<RangeFinding> = diff.files
        .filter { it.path.endsWith(".kt") && TEST_ROOTS.any { r -> it.path.startsWith(r) } }
        .mapNotNull { f ->
            val hit = diff.addedLines(f.path).firstOrNull { FOREIGN.containsMatchIn(it) } ?: return@mapNotNull null
            RangeFinding("foreign-test-framework", f.path, true, "`${hit.trim()}`: use kotlin.test")
        }
}

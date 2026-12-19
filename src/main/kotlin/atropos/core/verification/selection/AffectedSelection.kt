// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.selection

import atropos.core.verification.charter.CharterRegistry
import atropos.core.verification.oversight.BabysitterAssignment
import atropos.core.verification.oversight.SharedResources
import atropos.core.verification.tree.TreeOwnership
import atropos.core.verification.tree.VerificationTree
import java.math.BigInteger
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import kotlin.io.path.isDirectory
import kotlin.io.path.name

/** What one commit must run, and why each part is there. */
data class Selection(
    val owners: Set<String>,
    val ancestors: Set<String>,
    val babysitters: Set<String>,
    val tests: List<String>,
    val sentinels: List<String>,
    val skippedUncharted: Int
) {
    /** Tests to run if a sentinel fails: every charted test in the pillars the sentinels came from. */
    var escalation: List<String> = emptyList()
}

/**
 * SD12-TT-10. Selects checks through the purpose tree, not by package: the nodes that own the
 * changed files, their ancestors, and two babysitters per owner drawn with the commit SHA,
 * plus a sentinel sample of unrelated charted tests seeded with the same SHA. Tests with no
 * charter are not allowed to judge yet (SD12-TT-02) and are counted, not run.
 */
class AffectedSelection(
    private val repoRoot: Path,
    private val tree: VerificationTree,
    private val sentinelCount: Int = 3
) {
    private val ownership = TreeOwnership(tree, repoRoot)
    private val charted: Set<String> by lazy { CharterRegistry.load(repoRoot).charters.map { it.file }.toSet() }

    fun select(changed: List<String>, commitSha: String): Selection {
        val owners = changed.flatMap { file -> ownerOfAny(file) }.toSet()
        val ancestors = owners.flatMap { ancestorsOf(it) }.toSet()
        val resources = SharedResources(tree, repoRoot)
        val assignment = BabysitterAssignment(resources::between, resources::branchOf, { null })
        val babysitters = owners.flatMap { o -> assignment.draw(o, resources.capabilityIds(), commitSha).map { it.overseer } }.toSet() - owners
        val allTests = testFiles()
        val byNode = allTests.groupBy { nodeOfTest(it) }
        val wanted = (owners + babysitters).flatMap { byNode[it].orEmpty() }.toSet() +
            changed.filter { it.startsWith(TEST_ROOT) && it.endsWith(".kt") } +
            ancestors.flatMap { a -> drillTestsOf(a, allTests) }
        val runnable = wanted.filter { it in charted && Files.isRegularFile(repoRoot.resolve(it)) }.sorted()
        val pool = (allTests.filter { it in charted } - runnable.toSet()).sorted()
        val sentinels = sample(pool, commitSha)
        return Selection(owners, ancestors, babysitters, runnable, sentinels, wanted.count { it !in charted }).apply {
            escalation = sentinels.map { it to nodeOfTest(it)?.substringBefore('.') }
                .flatMap { (_, pillar) -> byNode.filterKeys { it != null && it.substringBefore('.') == pillar }.values.flatten() }
                .filter { it in charted }.distinct().sorted()
        }
    }

    /** Gradle `--tests` filter for a test file path. */
    fun filterFor(testFile: String): String = testFile.removePrefix(TEST_ROOT).removeSuffix(".kt").replace('/', '.')

    private fun ownerOfAny(file: String): List<String> = when {
        file.startsWith(TEST_ROOT) -> listOfNotNull(nodeOfTest(file))
        else -> ownership.ownersOf(file)
    }

    /** A test belongs to the node that owns the production package it mirrors. */
    private fun nodeOfTest(testFile: String): String? {
        val dir = testFile.removePrefix(TEST_ROOT).substringBeforeLast('/', "")
        return ownership.ownersOf("$MAIN_ROOT$dir/Probe.kt").singleOrNull()
    }

    private fun ancestorsOf(nodeId: String): List<String> {
        fun path(node: atropos.core.verification.tree.PurposeNode, trail: List<String>): List<String>? {
            if (node.id == nodeId) return trail
            return node.children.firstNotNullOfOrNull { path(it, trail + node.id) }
        }
        return path(tree.root, emptyList()).orEmpty()
    }

    /** An ancestor's check is its assembled drill, which lives in the tree package's drill test. */
    private fun drillTestsOf(ancestor: String, tests: List<String>): List<String> =
        if (tree.nodes[ancestor]?.children.isNullOrEmpty()) emptyList()
        else tests.filter { it.endsWith("/ParentDrillTest.kt") }

    private fun testFiles(): List<String> {
        val root = repoRoot.resolve(TEST_ROOT)
        if (!root.isDirectory()) return emptyList()
        return Files.walk(root).use { s ->
            s.filter { Files.isRegularFile(it) && it.name.endsWith(".kt") }
                .map { repoRoot.relativize(it).toString().replace('\\', '/') }.toList()
        }.sorted()
    }

    private fun sample(pool: List<String>, sha: String): List<String> {
        val left = pool.toMutableList()
        return List(minOf(sentinelCount, left.size)) { i ->
            val n = BigInteger(1, MessageDigest.getInstance("SHA-256").digest("$sha|sentinel|$i".toByteArray()))
            left.removeAt(n.mod(BigInteger.valueOf(left.size.toLong())).toInt())
        }
    }

    companion object {
        const val TEST_ROOT = "src/test/kotlin/"
        const val MAIN_ROOT = "src/main/kotlin/"
    }
}

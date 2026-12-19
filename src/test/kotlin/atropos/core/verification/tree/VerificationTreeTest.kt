package atropos.core.verification.tree

import atropos.core.dag.DAGNodeState
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-purpose-tree-01",
    guards = ["SD12-TT-04"],
    statement = "If the purpose tree is loaded, then a node with more than five children, an overseer of more than 150 nodes, a file-named node or a non if-then charter must be reported, every in-scope file must resolve to exactly one owner, and a parent must not be evaluable until every descendant is green.",
    hit = "Span and naming violations are reported, unowned and contested files are listed, and a parent with a red descendant is not evaluable.",
    miss = "A violating tree passes, an unowned file goes unreported, or a parent is evaluable while a child is red.",
    reviewBy = "2027-06-19"
)
class VerificationTreeTest {
    private fun leaf(id: String, owns: String, statement: String = "If x, then y.", title: String = "purpose") =
        """{"id":"$id","level":"CAPABILITY","title":"$title","statement":"$statement","owns":["$owns"],"children":[]}"""

    private fun tree(vararg children: String) =
        """{"scope":["src/main/kotlin/**/*.kt"],"root":{"id":"V","level":"VISION","title":"vision","statement":"If a, then b.","owns":[],"children":[${children.joinToString(",")}]}}"""

    @Test
    fun `well formed tree has no violations and maps to the engine DAG`() {
        val t = VerificationTree.parse(tree(leaf("C1", "src/main/kotlin/a/**"), leaf("C2", "src/main/kotlin/b/**")))
        assertEquals(emptyList(), t.violations())
        val dag = t.toDag()
        assertEquals(listOf("C1", "C2"), dag.nodes.getValue("V").dependencies)
        assertEquals(listOf("V"), dag.nodes.getValue("C1").parentIds)
    }

    @Test
    fun `more than five children is a violation`() {
        val t = VerificationTree.parse(tree(*Array(6) { leaf("C$it", "src/main/kotlin/x$it/**") }))
        assertTrue(t.violations().any { "children" in it })
    }

    @Test
    fun `file named nodes and non if-then charters are violations`() {
        val t = VerificationTree.parse(tree(leaf("C1", "a/**", title = "Foo.kt"), leaf("C2", "b/**", statement = "Does things")))
        val v = t.violations()
        assertTrue(v.any { "named after a file" in it })
        assertTrue(v.any { "if-then" in it })
    }

    @Test
    fun `parent is evaluable only when every descendant is green`() {
        val t = VerificationTree.parse(tree(leaf("C1", "a/**"), leaf("C2", "b/**")))
        assertFalse(t.evaluable("V", mapOf("C1" to DAGNodeState.COMPLETED, "C2" to DAGNodeState.FAILED)))
        assertTrue(t.evaluable("V", mapOf("C1" to DAGNodeState.COMPLETED, "C2" to DAGNodeState.COMPLETED)))
        assertTrue(t.evaluable("C1", emptyMap()))
    }

    @Test
    fun `ownership finds unowned and contested files on disk`() {
        val root = Files.createTempDirectory("tree")
        for (rel in listOf("src/main/kotlin/a/A.kt", "src/main/kotlin/b/B.kt", "src/main/kotlin/c/C.kt")) {
            Files.createDirectories(root.resolve(rel).parent)
            Files.writeString(root.resolve(rel), "class X")
        }
        val t = VerificationTree.parse(tree(leaf("C1", "src/main/kotlin/a/**"), leaf("C2", "src/main/kotlin/b/**"),
            leaf("C3", "src/main/kotlin/b/B.kt")))
        val ownership = TreeOwnership(t, root)
        assertEquals(listOf("src/main/kotlin/c/C.kt"), ownership.unownedFiles())
        assertEquals(listOf("src/main/kotlin/b/B.kt"), ownership.contestedFiles())
        assertEquals("C1", ownership.ownerOf("src/main/kotlin/a/A.kt"))
    }

    @Test
    fun `the repository's own tree owns every production file exactly once`() {
        val repo = generateSequence(java.nio.file.Path.of("").toAbsolutePath()) { it.parent }
            .first { Files.exists(it.resolve(VerificationTree.DEFAULT_PATH)) }
        val t = VerificationTree.load(repo)!!
        assertEquals(emptyList(), t.violations())
        val ownership = TreeOwnership(t, repo)
        assertEquals(emptyList(), ownership.unownedFiles())
        assertEquals(emptyList(), ownership.contestedFiles())
    }
}

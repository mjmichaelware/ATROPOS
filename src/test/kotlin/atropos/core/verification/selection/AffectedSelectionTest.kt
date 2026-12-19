package atropos.core.verification.selection

import atropos.core.verification.charter.Charter
import atropos.core.verification.tree.VerificationTree
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-affected-selection-01",
    guards = ["SD12-TT-10"],
    statement = "If a commit changes files, then the selection must contain the charted tests of the nodes owning those files, their ancestors' drills and their babysitters, plus a sentinel sample seeded with the commit SHA, and never an uncharted test.",
    hit = "A change under one capability selects that capability's charted tests and the parent drill test, never an uncharted test; the same SHA gives the same sentinels; sentinels are never already selected; escalation covers the sentinel's pillar.",
    miss = "Selection falls back to package directories, an uncharted test is run, sentinels change between runs of one commit, or a sentinel duplicates a selected test.",
    reviewBy = "2027-06-19"
)
class AffectedSelectionTest {
    private fun cap(id: String, dir: String) =
        """{"id":"$id","level":"CAPABILITY","title":"purpose $id","statement":"If x, then y.","owns":["src/main/kotlin/$dir/**"],"children":[]}"""

    private fun repo(): Path {
        val root = Files.createTempDirectory("selection")
        val tree = """{"scope":["src/main/kotlin/**/*.kt"],"root":{"id":"V","level":"VISION","title":"v","statement":"If a, then b.","owns":[],"children":[
            {"id":"P1","level":"PILLAR","title":"p1","statement":"If c, then d.","owns":[],"children":[${cap("P1.C1", "a")},${cap("P1.C2", "b")}]},
            {"id":"P2","level":"PILLAR","title":"p2","statement":"If e, then f.","owns":[],"children":[${cap("P2.C1", "c")},${cap("P2.C2", "d")}]}]}}"""
        write(root, ".atropos/verification-tree.json", tree)
        write(root, "src/main/kotlin/a/A.kt", "package a\nimport c.C\nclass A\n")
        write(root, "src/main/kotlin/b/B.kt", "package b\nclass B\n")
        write(root, "src/main/kotlin/c/C.kt", "package c\nimport a.A\nclass C\n")
        write(root, "src/main/kotlin/d/D.kt", "package d\nclass D\n")
        val charter = "§Charter(id = \"CH-%s\", guards = [\"SD12-TT-10\"], statement = \"If x, then y.\", hit = \"h\", miss = \"m\")\n".replace("§", "@")
        for ((path, charted) in listOf("a/ATest" to true, "a/OldTest" to false, "b/BTest" to true, "c/CTest" to true, "d/DTest" to true, "d/D2Test" to true)) {
            val pkg = path.substringBefore('/')
            val name = path.substringAfter('/')
            write(root, "src/test/kotlin/$path.kt", "package $pkg\n" + (if (charted) charter.format(name) else "") + "class $name\n")
        }
        return root
    }

    private fun write(root: Path, rel: String, text: String) {
        val f = root.resolve(rel)
        Files.createDirectories(f.parent)
        Files.writeString(f, text)
    }

    @Test
    fun `selection follows owners and babysitters and never runs uncharted tests`() {
        val root = repo()
        val selection = AffectedSelection(root, VerificationTree.load(root)!!, sentinelCount = 2)
        val s = selection.select(listOf("src/main/kotlin/a/A.kt"), "0123456789abcdef")
        assertEquals(setOf("P1.C1"), s.owners)
        assertEquals(setOf("V", "P1"), s.ancestors)
        assertEquals(setOf("P2.C1"), s.babysitters, "only C shares imports with A and sits on another branch")
        assertTrue("src/test/kotlin/a/ATest.kt" in s.tests)
        assertTrue("src/test/kotlin/c/CTest.kt" in s.tests)
        assertFalse(s.tests.any { "OldTest" in it })
        assertEquals(1, s.skippedUncharted)
        assertEquals("a.ATest", selection.filterFor("src/test/kotlin/a/ATest.kt"))
    }

    @Test
    fun `sentinels are reproducible from the SHA and never duplicate the selection`() {
        val root = repo()
        val selection = AffectedSelection(root, VerificationTree.load(root)!!, sentinelCount = 2)
        val first = selection.select(listOf("src/main/kotlin/a/A.kt"), "0123456789abcdef")
        val again = selection.select(listOf("src/main/kotlin/a/A.kt"), "0123456789abcdef")
        assertEquals(first.sentinels, again.sentinels)
        assertEquals(2, first.sentinels.size)
        assertTrue(first.sentinels.none { it in first.tests })
        assertTrue(first.escalation.isNotEmpty())
        assertTrue(first.escalation.none { "OldTest" in it })
    }
}

package atropos.core.verification.charter

import java.nio.file.Files
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

@Charter(
    id = "CH-charter-registry-01",
    guards = ["SD12-TT-02"],
    statement = "If a test file is parsed, then every test function must be reported as charted or uncharted, and a charter that is blank, guards nothing, or is not an if-then sentence must be reported as defective.",
    hit = "Charted tests are recognised, uncharted ones are listed by name, and defective charters are flagged.",
    miss = "An uncharted test is reported as charted, or a defective charter passes as usable."
)
class CharterRegistryTest {
    private val charted = """
        §Charter(id = "CH-a-01", guards = ["SD12-TT-02"], statement = "If f(x) runs, then y.", hit = "y", miss = "not y")
        class ATest {
            §Test
            fun `first`() {}
            §Test
            fun second() {}
        }
    """.trimIndent().replace("§", "@")

    @Test
    fun `class level charter covers every test in the file`() {
        val census = CharterRegistry.parse("ATest.kt", charted)
        assertEquals(listOf("ATest"), census.charters.map { it.scope })
        assertEquals(listOf("SD12-TT-02"), census.charters.single().guards)
        assertEquals("If f(x) runs, then y.", census.charters.single().statement)
        assertTrue(census.uncharted.isEmpty())
    }

    @Test
    fun `uncharted tests are listed by name`() {
        val census = CharterRegistry.parse("BTest.kt", "class BTest {\n §Test\n fun `lonely`() {}\n}".replace("§", "@"))
        assertEquals(listOf("lonely"), census.uncharted.map { it.scope })
    }

    @Test
    fun `defective charters are flagged`() {
        val bad = ChartedTest("f", "s", "", emptyList(), "Checks things", "", "", "")
        val defects = CharterRegistry.defects(bad)
        assertEquals(5, defects.size)
        val good = CharterRegistry.parse("ATest.kt", charted).charters.single()
        assertTrue(CharterRegistry.defects(good).isEmpty())
    }

    @Test
    fun `fingerprint changes when the goal changes`() {
        val good = CharterRegistry.parse("ATest.kt", charted).charters.single()
        assertEquals(CharterRegistry.fingerprint(good), CharterRegistry.fingerprint(good.copy(file = "elsewhere")))
        assertNotEquals(CharterRegistry.fingerprint(good), CharterRegistry.fingerprint(good.copy(miss = "anything")))
    }

    @Test
    fun `load finds duplicate ids across files`() {
        val root = Files.createTempDirectory("charters")
        val dir = root.resolve("src/test/kotlin/x").createDirectories()
        dir.resolve("ATest.kt").writeText(charted)
        dir.resolve("CTest.kt").writeText(charted.replace("ATest", "CTest"))
        val census = CharterRegistry.load(root)
        assertEquals(2, census.charters.size)
        assertEquals(setOf("CH-a-01"), census.duplicateIds)
    }
}

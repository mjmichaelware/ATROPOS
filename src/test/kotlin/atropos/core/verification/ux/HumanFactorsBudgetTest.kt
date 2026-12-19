package atropos.core.verification.ux

import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Paths
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-ux-budgets-01",
    guards = ["SD12-TT-12"],
    statement = "If a surface responds to a user action, then its contrast must be at least 4.5:1, its clickable targets at least 48 dp, its menus at most 7 items, its response at most 400 ms, and all six continuous answers must be on screen; each budget must be measured on the CLI, web and Android.",
    hit = "Known WCAG pairs give their published ratios, a 4.5:1 boundary is accepted and 4.4:1 refused, a screen missing one answer is reported, a 24dp clickable is flagged, and the repository's three surfaces each produce measurements.",
    miss = "Contrast is computed without gamma correction, a missing answer goes unreported, a small clickable passes, or a surface is silently skipped.",
    reviewBy = "2027-06-19"
)
class HumanFactorsBudgetTest {
    @Test
    fun `contrast follows the WCAG formula at the AA boundary`() {
        assertEquals(21.0, HumanFactorsBudget.contrastRatio(0x000000, 0xFFFFFF), 1e-9)
        assertTrue(HumanFactorsBudget.contrastRatio(0x767676, 0xFFFFFF) >= HumanFactorsBudget.CONTRAST_AA)
        assertFalse(HumanFactorsBudget.contrastRatio(0x777777, 0xFFFFFF) >= HumanFactorsBudget.CONTRAST_AA)
        assertEquals(0x0F131D, HumanFactorsBudget.parseColor("0xFF0F131D"))
        assertEquals(0x17211D, HumanFactorsBudget.parseColor("#17211d"))
    }

    @Test
    fun `a screen missing one answer is reported`() {
        assertEquals(emptyList(), HumanFactorsBudget.missingAnswers("Objective Doing Why Progress Next Evidence"))
        assertEquals(listOf("evidence"), HumanFactorsBudget.missingAnswers("Objective Doing Why Progress Next"))
    }

    @Test
    fun `a small clickable on android is flagged`() {
        val root = Files.createTempDirectory("ux")
        val dir = root.resolve(SurfaceMeasurements.ANDROID)
        Files.createDirectories(dir)
        Files.writeString(dir.resolve("Screen.kt"), "Box(Modifier.clickable { }.size(24.dp))\nBox(Modifier.size(8.dp))\n")
        val touch = SurfaceMeasurements(root).android().single { it.budget == "touch-target" }
        assertFalse(touch.withinBudget)
        assertTrue("24dp" in touch.measured)
    }

    @Test
    fun `every surface of this repository is measured`() {
        val measured = SurfaceMeasurements(Paths.get("").toAbsolutePath()).measureAll()
        assertEquals(setOf("cli", "web", "android"), measured.map { it.surface }.toSet())
        assertTrue(measured.single { it.surface == "cli" && it.budget == "six-answers" }.withinBudget)
    }
}

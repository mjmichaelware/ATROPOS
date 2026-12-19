// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.ux

import atropos.cli.config.ConfigurationManager
import atropos.cli.ui.DashboardRenderer
import atropos.cli.ui.TerminalTheme
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText

/**
 * SD12-TT-12. Measures every budget on the CLI, web and Android surfaces of this repository.
 * The CLI is measured at runtime (render time and the six answers on the home screen); web
 * and Android are measured from their sources (theme contrast, touch targets on clickable
 * elements, the six answers on screen components, command parity with the CLI).
 */
class SurfaceMeasurements(private val repoRoot: Path, private val clock: () -> Long = System::nanoTime) {

    fun measureAll(): List<BudgetMeasurement> = cli() + web() + android() + parity()

    fun cli(): List<BudgetMeasurement> {
        val renderer = DashboardRenderer(TerminalTheme(ConfigurationManager()))
        val start = clock()
        val lines = renderer.render(DashboardRenderer.DashboardState(), 80)
        val ms = (clock() - start) / 1_000_000
        val missing = HumanFactorsBudget.missingAnswers(lines.joinToString("\n"))
        return listOf(
            BudgetMeasurement("cli", "response", "$ms ms", ms <= HumanFactorsBudget.RESPONSE_MS, "DashboardRenderer.render"),
            BudgetMeasurement("cli", "six-answers", if (missing.isEmpty()) "all six" else "missing $missing", missing.isEmpty(), "home screen")
        )
    }

    fun web(): List<BudgetMeasurement> {
        val vars = sources(WEB, "css").flatMap { (path, text) ->
            CSS_VAR.findAll(text).map { Triple(path, it.groupValues[1], it.groupValues[2]) }.toList()
        }
        fun color(name: String) = vars.firstOrNull { it.second == name }?.let { HumanFactorsBudget.parseColor(it.third) }
        val contrast = listOf("--sg-text-primary", "--sg-text-secondary", "--sg-text-muted").mapNotNull { fg ->
            val f = color(fg) ?: return@mapNotNull null
            val b = color("--sg-surface") ?: color("--sg-canvas") ?: return@mapNotNull null
            val ratio = HumanFactorsBudget.contrastRatio(f, b)
            BudgetMeasurement("web", "contrast", "%.2f:1 %s".format(ratio, fg), ratio >= HumanFactorsBudget.CONTRAST_AA, "apps/web/src/styles")
        }
        val six = sources(WEB, "tsx").any { (_, t) -> HumanFactorsBudget.missingAnswers(t).isEmpty() }
        return contrast + BudgetMeasurement("web", "six-answers", if (six) "component renders all six" else "no component renders all six", six, "apps/web/src")
    }

    fun android(): List<BudgetMeasurement> {
        val files = sources(ANDROID, "kt")
        val theme = files.firstOrNull { it.first.endsWith("AtroposCyberTheme.kt") }?.second.orEmpty()
        fun color(name: String) = Regex("""val\s+$name\s*:\s*Color\s*=\s*Color\((0x[0-9A-Fa-f]{8})\)""").find(theme)
            ?.groupValues?.get(1)?.let(HumanFactorsBudget::parseColor)
        val bg = color("panelSurface")
        val contrast = listOf("textPrimary", "textSecondary", "textMuted").mapNotNull { fg ->
            val f = color(fg) ?: return@mapNotNull null
            val ratio = HumanFactorsBudget.contrastRatio(f, bg ?: return@mapNotNull null)
            BudgetMeasurement("android", "contrast", "%.2f:1 %s".format(ratio, fg), ratio >= HumanFactorsBudget.CONTRAST_AA, "AtroposCyberTheme.kt")
        }
        val small = files.flatMap { (path, text) ->
            text.lineSequence().withIndex().filter { (_, l) -> "clickable" in l || "IconButton" in l }.mapNotNull { (i, l) ->
                TOUCH.find(l)?.groupValues?.get(1)?.toInt()?.takeIf { it < HumanFactorsBudget.TOUCH_TARGET_DP }?.let { "$path:${i + 1} ${it}dp" }
            }.toList()
        }
        val six = files.any { (_, t) -> HumanFactorsBudget.missingAnswers(t).isEmpty() }
        return contrast + listOf(
            BudgetMeasurement("android", "touch-target", if (small.isEmpty()) "no clickable under 48dp" else small.take(5).joinToString(), small.isEmpty(), ANDROID),
            BudgetMeasurement("android", "six-answers", if (six) "a screen renders all six" else "no screen renders all six", six, ANDROID)
        )
    }

    /** Commands the CLI offers that the other surfaces never mention by name. */
    fun parity(): List<BudgetMeasurement> {
        val catalog = repoRoot.resolve("src/main/kotlin/atropos/cli/commands/SystemCommandCatalog.kt")
        val commands = if (catalog.isRegularFile()) COMMAND.findAll(catalog.readText()).map { it.groupValues[1] }.toSet() else emptySet()
        return listOf(WEB to "tsx", ANDROID to "kt").map { (root, ext) ->
            val text = sources(root, ext).joinToString("\n") { it.second }
            val missing = commands.filter { !Regex("""\b${Regex.escape(it)}\b""").containsMatchIn(text) }.sorted()
            val surface = if (root == WEB) "web" else "android"
            BudgetMeasurement(surface, "command-parity", "${commands.size - missing.size}/${commands.size}" +
                if (missing.isEmpty()) "" else " missing ${missing.take(6)}", missing.isEmpty(), root)
        }
    }

    private fun sources(root: String, ext: String): List<Pair<String, String>> {
        val dir = repoRoot.resolve(root)
        if (!dir.isDirectory()) return emptyList()
        return Files.walk(dir).use { s ->
            s.filter { it.isRegularFile() && it.extension == ext && ".test." !in it.fileName.toString() }
                .map { repoRoot.relativize(it).toString().replace('\\', '/') to it.readText() }.toList()
        }
    }

    companion object {
        const val WEB = "apps/web/src"
        const val ANDROID = "app/src/main/java/com/atropos/android/app"
        private val CSS_VAR = Regex("""(--[a-z0-9-]+)\s*:\s*(#[0-9A-Fa-f]{6})\b""")
        private val TOUCH = Regex("""\.(?:size|height|requiredSize)\((\d+)\.dp\)""")
        private val COMMAND = Regex("""SystemCommandEntry\(\s*\d+\s*,\s*"([a-z][a-z0-9-]*)"""")
    }
}

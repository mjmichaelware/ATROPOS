// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.verification.ux

import kotlin.math.pow

/**
 * SD12-TT-12. Measurable human-factors limits for any surface ATROPOS presents or generates:
 * the Doherty threshold (400 ms), working-memory span for menus (7 items), minimum touch
 * targets (48 dp), WCAG 2.x AA contrast (4.5:1 for body text) and the six continuous answers.
 */
object HumanFactorsBudget {
    const val RESPONSE_MS = 400L
    const val MENU_ITEMS = 7
    const val TOUCH_TARGET_DP = 48
    const val CONTRAST_AA = 4.5
    val SIX_ANSWERS = listOf("objective", "doing", "why", "progress", "next", "evidence")

    /** WCAG relative-luminance contrast ratio between two opaque sRGB colours given as 0xRRGGBB. */
    fun contrastRatio(foreground: Int, background: Int): Double {
        val a = luminance(foreground)
        val b = luminance(background)
        return (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
    }

    private fun luminance(rgb: Int): Double {
        fun channel(shift: Int): Double {
            val c = ((rgb shr shift) and 0xFF) / 255.0
            return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }

    /** Parses `#RRGGBB`, `0xFFRRGGBB` or `0xRRGGBB` into 0xRRGGBB; alpha is dropped. */
    fun parseColor(text: String): Int? {
        val hex = text.trim().removePrefix("#").removePrefix("0x").removePrefix("0X")
        return when (hex.length) {
            6 -> hex.toIntOrNull(16)
            8 -> hex.takeLast(6).toIntOrNull(16)
            else -> null
        }
    }

    /** The answer names missing from a rendered screen, compared case-insensitively. */
    fun missingAnswers(rendered: String): List<String> = SIX_ANSWERS.filter { !rendered.contains(it, ignoreCase = true) }
}

/** One measured budget on one surface. */
data class BudgetMeasurement(val surface: String, val budget: String, val measured: String, val withinBudget: Boolean, val where: String)

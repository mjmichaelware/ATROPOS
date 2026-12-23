/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.verification

import atropos.core.verification.charter.Charter
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@Charter(
    id = "CH-presentation-isolation-01",
    guards = ["SD12-TT-07"],
    statement = "If a data or execution file imports screen code, then the architecture check reports it.",
    hit = "A Compose, Swing or React import in a core or data folder is reported; the same import in a screen folder is not.",
    miss = "The check exists by name and never looks at a file.",
    reviewBy = "2027-06-23"
)
class PresentationIsolationTest {
    private val root = Files.createTempDirectory("atropos-screens-")

    private fun reported(path: String, text: String): List<String> {
        val file = root.resolve(path)
        Files.createDirectories(file.parent)
        Files.writeString(file, text)
        return ArchitectureComplianceChecker().checkFiles(listOf(file.toFile())).violations.map { it.invariant }
    }

    @Test
    fun screen_code_in_a_core_or_data_folder_is_reported() {
        val expected = listOf("presentation.isolated_from_data_and_execution")

        assertEquals(expected, reported("src/main/kotlin/app/core/Store.kt", "package app.core\nimport androidx.compose.runtime.Composable\nclass Store { val a = 1 }\n"))
        assertEquals(expected, reported("src/main/kotlin/app/data/Table.kt", "package app.data\nimport javax.swing.JTable\nclass Table { val a = 1 }\n"))
        assertEquals(expected, reported("src/data/orders.ts", "import { useState } from 'react'\nexport const orders = []\n"))
    }

    @Test
    fun screen_code_in_a_screen_folder_and_plain_core_code_are_fine() {
        assertTrue(reported("src/main/kotlin/app/ui/Home.kt", "package app.ui\nimport androidx.compose.runtime.Composable\nclass Home { val a = 1 }\n").isEmpty())
        assertTrue(reported("src/core/ui/Button.tsx", "import React from 'react'\nexport const Button = () => null\n").isEmpty())
        assertTrue(reported("src/main/kotlin/app/core/Plain.kt", "package app.core\nimport java.nio.file.Path\nclass Plain(val path: Path)\n").isEmpty())
    }

    @Test
    fun a_project_that_lives_in_a_folder_called_data_is_not_judged_by_it() {
        assertTrue(reported("data/core/src/main/kotlin/app/Home.kt", "package app\nimport javax.swing.JFrame\nclass Home { val a = 1 }\n").isEmpty())
    }
}

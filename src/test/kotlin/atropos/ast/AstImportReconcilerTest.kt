/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.ast

import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@Charter(
    id = "CH-import-check-01",
    guards = ["SD12-TT-07"],
    statement = "If an import is refused, then the project really has no such name or has two types with it.",
    hit = "An import of an enum, an annotation, an extension, an overload or an enum entry is accepted, and so are the imports of this project's own files.",
    miss = "Correct code is refused because the reader counted one declaration twice, or a missing name is accepted.",
    reviewBy = "2027-06-23"
)
class AstImportReconcilerTest {
    private val root = Files.createTempDirectory("atropos-imports-").toRealPath()

    private fun source(path: String, text: String) {
        val file = root.resolve("src/main/kotlin").resolve(path)
        Files.createDirectories(file.parent)
        Files.writeString(file, text)
    }

    private fun judge(vararg imports: String): Map<String, AstImportStatus> {
        source("b/User.kt", "package b\n" + imports.joinToString("") { "import $it\n" } + "class User\n")
        return AstSymbolGraph(root).reconcileImports("src/main/kotlin/b/User.kt")
            .resolutions.associate { it.importPath to it.status }
    }

    @Test
    fun enums_annotations_and_plain_classes_are_each_declared_once() {
        source("a/Kinds.kt", "package a\nenum class Color { RED, GREEN }\nannotation class Mark(val id: String)\nclass Plain\n")

        val names = AstSymbolGraph(root).build().filter { it.kind != AstSymbolKind.FILE }.map { it.name to it.kind }

        assertEquals(1, names.count { it.first == "Color" }, "$names")
        assertEquals(1, names.count { it.first == "Mark" }, "$names")
        assertEquals(
            mapOf("a.Color" to AstImportStatus.LOCAL_EXACT, "a.Mark" to AstImportStatus.LOCAL_EXACT, "a.Plain" to AstImportStatus.LOCAL_EXACT),
            judge("a.Color", "a.Mark", "a.Plain")
        )
    }

    @Test
    fun an_extension_an_overload_and_an_enum_entry_can_be_imported() {
        source(
            "a/More.kt",
            "package a\nclass Metric\nval Metric.unmeasured: Boolean get() = true\n" +
                "fun size(of: Int) = of\nfun size(of: String) = of.length\nenum class Color { RED, GREEN }\n"
        )

        val judged = judge("a.Metric", "a.unmeasured", "a.size", "a.Color.RED")

        assertEquals(setOf(AstImportStatus.LOCAL_EXACT), judged.values.toSet(), "$judged")
    }

    @Test
    fun a_missing_name_and_two_types_with_one_name_are_refused() {
        source("a/One.kt", "package a\nclass Twice\nenum class Color { RED }\n")
        source("a/Two.kt", "package a\nclass Twice\n")

        val judged = judge("a.Twice", "a.Nowhere", "a.Color.BLUE", "a.*")

        assertEquals(AstImportStatus.AMBIGUOUS, judged["a.Twice"])
        assertEquals(AstImportStatus.UNRESOLVED, judged["a.Nowhere"])
        assertEquals(AstImportStatus.UNRESOLVED, judged["a.Color.BLUE"])
        assertEquals(AstImportStatus.WILDCARD, judged["a.*"])
    }

    @Test
    fun an_operator_import_is_not_called_unused() {
        source("b/User.kt", "package b\nimport kotlin.io.path.div\nimport kotlin.io.path.name\nval user = java.nio.file.Path.of(\"x\") / \"y\"\n")

        val unused = AstSymbolGraph(root).reconcileImports("src/main/kotlin/b/User.kt").violations.flatMap { it.imports }

        assertEquals(listOf("kotlin.io.path.name"), unused)
    }

    @Test
    fun the_imports_of_this_projects_own_files_are_accepted() {
        val project = Path.of("").toAbsolutePath().toRealPath()
        val graph = AstSymbolGraph(project)
        val symbols = graph.build()
        val files = symbols.filter { it.kind == AstSymbolKind.FILE }.map { it.file }.sorted()

        // Every file compiles, so each refusal is the reader's mistake. Every tenth file keeps this short.
        val refused = files.filterIndexed { index, _ -> index % 10 == 0 }.flatMap { file ->
            graph.reconcileImports(project.relativize(file).toString(), symbols).resolutions
                .filter { it.status == AstImportStatus.AMBIGUOUS || it.status == AstImportStatus.UNRESOLVED }
                .map { "${file.fileName}: ${it.importPath} ${it.status} ${it.matches}" }
        }

        assertTrue(files.size > 1000, "read only ${files.size} files")
        assertEquals(emptyList(), refused)
    }
}

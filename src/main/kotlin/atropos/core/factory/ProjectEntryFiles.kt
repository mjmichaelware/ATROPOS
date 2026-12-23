/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.factory

/** Where a small project's program and its tests go: the places its verify.sh looks. */
data class ProjectEntryFiles(val main: String, val test: String) {
    companion object {
        /** Null for a language ATROPOS has no layout for, so that nothing is written in a wrong place. */
        fun of(language: ProjectLanguage, packageName: String): ProjectEntryFiles? = when (language) {
            ProjectLanguage.PYTHON -> ProjectEntryFiles("main.py", "tests/test_main.py")
            ProjectLanguage.TYPESCRIPT -> ProjectEntryFiles("src/main.ts", "src/main.test.ts")
            ProjectLanguage.GO -> ProjectEntryFiles("main.go", "main_test.go")
            ProjectLanguage.RUST -> ProjectEntryFiles("src/main.rs", "tests/test_main.rs")
            ProjectLanguage.JAVA -> ProjectEntryFiles(
                "src/main/java/$packageName/Main.java", "src/test/java/$packageName/MainTest.java"
            )
            ProjectLanguage.KOTLIN -> ProjectEntryFiles(
                "src/main/kotlin/$packageName/Main.kt", "src/test/kotlin/$packageName/MainTest.kt"
            )
            else -> null
        }
    }
}

/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.worktree

import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

@Charter(
    id = "CH-carry-over-01",
    guards = ["SD12-AF-02"],
    statement = "If work is moved between the project and an isolated copy, then the copy holds the project as it is now and only permitted files come back.",
    hit = "Edited, new and deleted files arrive in the copy; a file inside the territory and free of secrets comes back.",
    miss = "The copy silently holds older code, or a file outside the territory or holding a secret reaches the project.",
    reviewBy = "2027-06-23"
)
class WorktreeCarryOverTest {
    private val root = Files.createTempDirectory("atropos-carry-over-").also { root ->
        write(root, "src/Kept.kt", "old\n")
        write(root, "src/Removed.kt", "old\n")
        listOf(
            listOf("init", "-q"),
            listOf("add", "."),
            listOf("-c", "user.name=ATROPOS Test", "-c", "user.email=atropos@example.invalid", "commit", "-q", "-m", "initial")
        ).forEach { git(root, it) }
    }
    private val service = IsolatedWorktreeService(root)
    private val carryOver = WorktreeCarryOver(root)
    private val record = service.createWorktree("job", listOf("src")).record ?: error("no worktree")

    @AfterTest
    fun cleanUp() {
        service.removeWorktree(record.id)
    }

    @Test
    fun the_copy_holds_the_project_as_it_is_now() {
        write(root, "src/Kept.kt", "new\n")
        write(root, "src/Added.kt", "added\n")
        Files.delete(root.resolve("src/Removed.kt"))
        write(root, ".atropos/state.txt", "engine state\n")

        assertNull(carryOver.bringIn(record))

        assertEquals("new\n", Files.readString(record.worktreePath.resolve("src/Kept.kt")))
        assertEquals("added\n", Files.readString(record.worktreePath.resolve("src/Added.kt")))
        assertFalse(Files.exists(record.worktreePath.resolve("src/Removed.kt")))
        assertFalse(Files.exists(record.worktreePath.resolve(".atropos/state.txt")))
        assertEquals(emptyList(), carryOver.changedIn(record))
    }

    @Test
    fun only_what_the_step_changed_is_reported_and_a_permitted_file_comes_back() {
        write(root, "src/Kept.kt", "new\n")
        carryOver.bringIn(record)
        write(record.worktreePath, "src/Made.kt", "made\n")

        assertEquals(listOf("src/Made.kt"), carryOver.changedIn(record))
        assertNull(carryOver.bringBack(record, "src/Made.kt"))
        assertEquals("made\n", Files.readString(root.resolve("src/Made.kt")))
    }

    @Test
    fun files_outside_the_territory_or_holding_a_secret_stay_out() {
        write(record.worktreePath, "docs/Note.md", "note\n")
        write(record.worktreePath, "src/Key.kt", "val key = \"" + "sk-" + "a1B2c3D4".repeat(6) + "\"\n")

        assertEquals("outside the step's territory: docs/Note.md", carryOver.bringBack(record, "docs/Note.md"))
        assertEquals("the file holds a secret: src/Key.kt", carryOver.bringBack(record, "src/Key.kt"))
        assertEquals("unsafe path: ../escape.kt", carryOver.bringBack(record, "../escape.kt"))
        assertFalse(Files.exists(root.resolve("docs/Note.md")))
        assertFalse(Files.exists(root.resolve("src/Key.kt")))
    }

    private fun write(base: Path, path: String, text: String) {
        val file = base.resolve(path)
        Files.createDirectories(file.parent)
        Files.writeString(file, text)
    }

    private fun git(directory: Path, arguments: List<String>) {
        val process = ProcessBuilder(listOf("git") + arguments).directory(directory.toFile()).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "git ${arguments.first()} failed: $output" }
    }
}

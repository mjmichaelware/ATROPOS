package atropos.core.worktree

import atropos.core.memory.LocalMemoryStore
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-worktree-merge-01",
    guards = ["SD12-AF-02"],
    statement = "If work from an isolated copy is merged, then the project holds exactly that work, and nothing outside the step's territory was touched.",
    hit = "Edited, new and binary files arrive byte for byte, whatever the person's git settings are.",
    miss = "A valid change cannot be merged, or a file outside the territory gets in because its name went unseen.",
    reviewBy = "2027-06-23"
)
class IsolatedWorktreeServiceTest {
    @Test
    fun writeFile_refuses_blank_content_before_touching_worktree() {
        val root = Files.createTempDirectory("atropos-worktree-empty-write-")
        initializeGitRepo(root)
        val memory = LocalMemoryStore(root.resolve(".atropos/memory").toFile(), env = emptyMap())
        val service = IsolatedWorktreeService(root, memoryStore = memory)
        val created = service.createWorktree("job-empty-write", listOf("src"))
        val record = created.record ?: error(created.message)

        assertTrue(!service.writeFile(record.id, "src/Empty.kt", "   "))
        assertTrue(!Files.exists(record.worktreePath.resolve("src/Empty.kt")))
        assertTrue(memory.findBySubject("territory_violation", record.id).any { it.tags.contains("denied") })
    }

    @Test
    fun writeFile_refuses_parent_escape_before_touching_worktree() {
        val root = Files.createTempDirectory("atropos-worktree-parent-escape-")
        initializeGitRepo(root)
        val memory = LocalMemoryStore(root.resolve(".atropos/memory").toFile(), env = emptyMap())
        val service = IsolatedWorktreeService(root, memoryStore = memory)
        val created = service.createWorktree("job-parent-escape", listOf("src"))
        val record = created.record ?: error(created.message)
        val outside = record.worktreePath.parent.resolve("escaped.kt")

        assertTrue(!service.writeFile(record.id, "src/../escaped.kt", "package escaped"))
        assertTrue(!Files.exists(outside))
        assertTrue(memory.findBySubject("territory_violation", record.id).any {
            it.body.contains("src/../escaped.kt") && it.tags.contains("denied")
        })
    }

    @Test
    fun createWorktreeFailsWhenBaselineCommitIsUnavailable() {
        val root = Files.createTempDirectory("atropos-worktree-no-baseline-")
        ProcessBuilder("git", "init")
            .directory(root.toFile())
            .redirectErrorStream(true)
            .start()
            .waitFor()
        val service = IsolatedWorktreeService(root, memoryStore = LocalMemoryStore(root.resolve(".atropos/memory").toFile(), env = emptyMap()))

        val result = service.createWorktree("job-no-baseline", listOf("src/main/kotlin/atropos"))

        assertFalse(result.ok)
        assertTrue(result.message.contains("baseline commit unavailable"), result.message)
    }

    @Test
    fun applyPatchRefusesOutOfTerritoryPatchBeforeMutation() {
        val root = Files.createTempDirectory("atropos-worktree-territory-")
        val memory = LocalMemoryStore(root.resolve(".atropos/memory").toFile(), env = emptyMap())
        val service = IsolatedWorktreeService(root, memoryStore = memory)
        val record = WorktreeRecord(
            id = "wt-test",
            jobId = "job-test",
            worktreePath = root,
            territory = listOf("src/main/kotlin/atropos/core/agent"),
            createdAt = Instant.EPOCH,
            updatedAt = Instant.EPOCH,
            metaFile = root.resolve(".atropos/worktrees/wt-test.meta")
        )
        // Seeded through the extracted store rather than by reflecting on a
        // private method, which is both what the service now does and a seam
        // that cannot silently break the next time persistence moves.
        WorktreeRecordStore(root.resolve(".atropos/worktrees").normalize()).write(record)

        val patch = """
            diff --git a/src/main/kotlin/atropos/core/provider/Leak.kt b/src/main/kotlin/atropos/core/provider/Leak.kt
            new file mode 100644
            --- /dev/null
            +++ b/src/main/kotlin/atropos/core/provider/Leak.kt
            @@ -0,0 +1 @@
            +package atropos.core.provider
        """.trimIndent()

        assertFalse(service.applyPatch("wt-test", patch))
        assertFalse(Files.exists(root.resolve("src/main/kotlin/atropos/core/provider/Leak.kt")))
        assertTrue(memory.findBySubject("territory_violation", "wt-test").any {
            it.body.contains("src/main/kotlin/atropos/core/provider/Leak.kt") &&
                it.tags.contains("denied")
        })
    }

    @Test
    fun verifyAndMerge_refuses_a_clean_worktree_without_marking_it_verified() {
        val root = Files.createTempDirectory("atropos-worktree-empty-merge-")
        initializeGitRepo(root)
        val service = IsolatedWorktreeService(
            root,
            memoryStore = LocalMemoryStore(root.resolve(".atropos/memory").toFile(), env = emptyMap())
        )

        val created = service.createWorktree("job-empty-merge", listOf("src"))
        val record = created.record ?: error(created.message)

        val result = service.verifyAndMerge(record.id)

        assertFalse(result.ok, result.message)
        assertTrue(result.message.contains("no source diff"), result.message)
        val persisted = service.readWorktree(record.id) ?: error("missing worktree record")
        assertFalse(persisted.verified)
        assertFalse(persisted.mergedBack)
        assertTrue(Files.exists(record.worktreePath), "failed verification must retain the worktree for inspection")
    }

    @Test
    fun intentToAdd_refuses_secret_bearing_staged_bytes_before_git_add() {
        val root = Files.createTempDirectory("atropos-worktree-staged-secret-")
        initializeGitRepo(root)
        val service = IsolatedWorktreeService(root)
        val created = service.createWorktree("job-secret", listOf("src"))
        val record = created.record ?: error(created.message)
        val target = record.worktreePath.resolve("src/Config.kt")
        Files.createDirectories(target.parent)
        Files.writeString(target, "package test\nconst val OPENAI_API_KEY = \"sk-ABCDEFGHIJKLMNOPQRSTUVWX\"\n")

        val result = service.intentToAdd(record.id, "src/Config.kt")

        assertTrue(!result.ok, result.message)
        assertTrue(result.message.contains("secret-bearing"), result.message)
    }

    @Test
    fun verifyAndMerge_refuses_unbounded_shell_verification_command() {
        val root = Files.createTempDirectory("atropos-worktree-command-injection-")
        initializeGitRepo(root)
        val memory = LocalMemoryStore(root.resolve(".atropos/memory").toFile(), env = emptyMap())
        val service = IsolatedWorktreeService(root, memoryStore = memory)
        val created = service.createWorktree("job-command-injection", listOf("src"))
        val record = created.record ?: error(created.message)
        val marker = root.resolve("shell-escaped.txt")

        val result = service.verifyAndMerge(
            record.id,
            "git diff --check; touch ${marker.fileName}"
        )

        assertTrue(!result.ok)
        assertTrue(result.message.contains("verification command refused"), result.message)
        assertTrue(!Files.exists(marker))
        assertTrue(!service.readWorktree(record.id)!!.verified)
    }

    @Test
    fun verifyAndMerge_brings_back_exactly_what_was_changed() {
        val root = Files.createTempDirectory("atropos-worktree-merge-")
        initializeGitRepo(root)
        git(root, "config", "diff.noprefix", "true")
        git(root, "config", "color.ui", "always")
        val (service, record) = copyOf(root)
        val picture = byteArrayOf(0, 1, 2, 10, 13, -1)
        Files.writeString(record.worktreePath.resolve("src/Seed.kt"), "const val SEED = false\n")
        Files.writeString(record.worktreePath.resolve("src/two words.kt"), "const val WORDS = 2\n")
        Files.write(record.worktreePath.resolve("src/picture.bin"), picture)
        git(record.worktreePath, "add", "-N", ".")

        val merged = service.verifyAndMerge(record.id)

        assertTrue(merged.ok, merged.message)
        assertEquals("const val SEED = false\n", Files.readString(root.resolve("src/Seed.kt")))
        assertEquals("const val WORDS = 2\n", Files.readString(root.resolve("src/two words.kt")))
        assertContentEquals(picture, Files.readAllBytes(root.resolve("src/picture.bin")))
    }

    @Test
    fun verifyAndMerge_refuses_any_file_outside_the_territory_whatever_its_name() {
        for (name in listOf("plain.kt", "two words.kt", "quo\"ted.kt")) {
            val root = Files.createTempDirectory("atropos-worktree-outside-")
            initializeGitRepo(root)
            val (service, record) = copyOf(root)
            Files.writeString(record.worktreePath.resolve(name), "const val OUT = 1\n")
            git(record.worktreePath, "add", "-N", ".")

            val merged = service.verifyAndMerge(record.id)

            assertFalse(merged.ok, name)
            assertTrue(merged.message.contains("territory violation"), merged.message)
            assertFalse(Files.exists(root.resolve(name)), name)
        }
    }

    @Test
    fun verifyAndMerge_refuses_to_take_a_file_from_outside_by_renaming_it() {
        val root = Files.createTempDirectory("atropos-worktree-rename-")
        initializeGitRepo(root)
        Files.writeString(root.resolve("Keep.kt"), "const val KEEP = true\nconst val WHY = 1\n")
        git(root, "add", "Keep.kt")
        git(root, "commit", "-m", "keep")
        val (service, record) = copyOf(root)
        git(record.worktreePath, "mv", "Keep.kt", "src/Taken.kt")

        val merged = service.verifyAndMerge(record.id)

        assertFalse(merged.ok, merged.message)
        assertTrue(merged.message.contains("Keep.kt"), merged.message)
        assertTrue(Files.exists(root.resolve("Keep.kt")))
        assertFalse(Files.exists(root.resolve("src/Taken.kt")))
    }

    @Test
    fun verifyAndMerge_refuses_a_patch_that_was_cut_off_or_cannot_be_read() {
        val changes = mapOf("long.txt" to "x\n".repeat(30_000).toByteArray(), "latin.txt" to byteArrayOf(-28, 10))
        for ((name, content) in changes) {
            val root = Files.createTempDirectory("atropos-worktree-unreadable-")
            initializeGitRepo(root)
            val (service, record) = copyOf(root)
            Files.write(record.worktreePath.resolve("src").resolve(name), content)
            git(record.worktreePath, "add", "-N", ".")

            val merged = service.verifyAndMerge(record.id)

            assertFalse(merged.ok, name)
            assertFalse(Files.exists(root.resolve("src").resolve(name)), name)
        }
    }

    private fun copyOf(root: java.nio.file.Path): Pair<IsolatedWorktreeService, WorktreeRecord> {
        val memory = LocalMemoryStore(root.resolve(".atropos/memory").toFile(), env = emptyMap())
        val service = IsolatedWorktreeService(root, memoryStore = memory)
        val created = service.createWorktree("job-merge", listOf("src"))
        return service to (created.record ?: error(created.message))
    }

    private fun initializeGitRepo(repoRoot: java.nio.file.Path) {
        git(repoRoot, "init")
        Files.createDirectories(repoRoot.resolve("src"))
        Files.writeString(repoRoot.resolve("src/Seed.kt"), "const val SEED = true\n")
        git(repoRoot, "config", "user.email", "atropos@example.invalid")
        git(repoRoot, "config", "user.name", "ATROPOS Test")
        git(repoRoot, "add", ".")
        git(repoRoot, "commit", "-m", "initial")
    }

    private fun git(repoRoot: java.nio.file.Path, vararg args: String) {
        val process = ProcessBuilder(listOf("git") + args)
            .directory(repoRoot.toFile())
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().readText()
        val exit = process.waitFor()
        check(exit == 0) { "git ${args.joinToString(" ")} failed: $output" }
    }
}

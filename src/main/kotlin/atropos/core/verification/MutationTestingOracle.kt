/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.verification

import atropos.core.toolchain.LanguageToolchainDriver
import atropos.core.parser.TreeSitterGrammarBridge
import java.nio.file.Files
import java.nio.file.Path
import java.util.Random

data class MutationReport(
    val totalMutants: Int,
    val killedMutants: Int,
    val killRate: Double,
    val passed: Boolean,
    val survivedMutants: List<String> = emptyList()
) {
    val killRatio: Double get() = killRate
}

class MutationTestingOracle(
    private val minKillRate: Double = 0.850,
    private val astBridge: TreeSitterGrammarBridge = TreeSitterGrammarBridge(),
    private val random: Random = Random()
) {
    fun evaluate(worktree: Path, driver: LanguageToolchainDriver): MutationReport {
        val sourceFiles = mutableListOf<String>()
        if (Files.exists(worktree)) {
            Files.walk(worktree).use { stream ->
                stream.filter { Files.isRegularFile(it) }
                    .filter { p ->
                        val name = p.fileName.toString()
                        (name.endsWith(".kt") || name.endsWith(".rs") || name.endsWith(".ts") ||
                            name.endsWith(".go") || name.endsWith(".py")) && !name.contains("Test")
                    }
                    .forEach { sourceFiles.add(worktree.relativize(it).toString()) }
            }
        }

        if (sourceFiles.isEmpty()) {
            return MutationReport(
                totalMutants = 0,
                killedMutants = 0,
                killRate = 1.0,
                passed = true
            )
        }

        return evaluateMutationScore(worktree, driver, sourceFiles)
    }

    fun evaluateMutationScore(
        worktree: Path,
        testRunner: () -> Boolean,
        sourceFiles: List<Path>
    ): Double {
        val originalContents = mutableMapOf<Path, String>()
        val mutations = mutableListOf<Pair<Path, String>>()

        for (file in sourceFiles) {
            val targetFile = if (file.isAbsolute) file else worktree.resolve(file)
            if (!Files.isRegularFile(targetFile)) continue
            val originalCode = Files.readString(targetFile)
            originalContents[targetFile] = originalCode
            val mutatedList = generateMutations(originalCode)
            for (mutated in mutatedList) {
                mutations.add(targetFile to mutated)
            }
        }

        if (mutations.isEmpty()) {
            return 1.0
        }

        val baselinePassed = try { testRunner() } catch (_: Throwable) { false }
        if (!baselinePassed) {
            throw VerificationException("Mutation testing baseline test runner failed on original code")
        }

        var killed = 0
        for ((targetFile, mutatedCode) in mutations) {
            val originalCode = originalContents[targetFile] ?: continue
            try {
                Files.writeString(targetFile, mutatedCode)
                val testPassed = try { testRunner() } catch (_: Throwable) { false }
                if (!testPassed) {
                    killed++
                }
            } finally {
                Files.writeString(targetFile, originalCode)
            }
        }

        val score = killed.toDouble() / mutations.size
        if (score < minKillRate) {
            throw VerificationException("Mutation score $score below required threshold $minKillRate")
        }
        return score
    }

    fun evaluateMutationScore(
        worktreeRoot: Path,
        driver: LanguageToolchainDriver,
        sourceFiles: List<String>
    ): MutationReport {
        val allMutations = mutableListOf<String>()
        val originalSources = mutableMapOf<String, String>()

        for (filePath in sourceFiles) {
            val path = worktreeRoot.resolve(filePath)
            if (!Files.isRegularFile(path)) continue
            val source = Files.readString(path)
            originalSources[filePath] = source

            val mutations = generateMutations(source)
            allMutations.addAll(mutations.map { filePath + ":" + it })
        }

        val baselineTestResult = driver.test(worktreeRoot)
        if (baselineTestResult.exitCode != 0) {
            return MutationReport(
                totalMutants = allMutations.size,
                killedMutants = 0,
                killRate = 0.0,
                passed = false,
                survivedMutants = allMutations
            )
        }

        var killed = 0
        val survived = mutableListOf<String>()

        for (mutation in allMutations) {
            val parts = mutation.split(":", limit = 2)
            val filePath = parts[0]
            val mutatedCode = parts[1]
            val originalCode = originalSources[filePath] ?: continue

            try {
                Files.writeString(worktreeRoot.resolve(filePath), mutatedCode)
                val testResult = driver.test(worktreeRoot)
                Files.writeString(worktreeRoot.resolve(filePath), originalCode)

                if (testResult.exitCode != 0) {
                    killed++
                } else {
                    survived.add(mutation)
                }
            } catch (e: Exception) {
                try {
                    Files.writeString(worktreeRoot.resolve(filePath), originalCode)
                } catch (e2: Exception) {}
                survived.add(mutation)
            }
        }

        val total = allMutations.size
        val ratio = if (total > 0) killed.toDouble() / total else 1.0
        val passed = ratio >= minKillRate

        return MutationReport(
            totalMutants = total,
            killedMutants = killed,
            killRate = ratio,
            passed = passed,
            survivedMutants = survived
        )
    }

    /**
     * Whole-file mutants, each differing from [source] on exactly one line. Writing a lone mutated
     * line over the file (the previous behaviour) made every mutant fail to compile and count as
     * killed, inflating the score; SD12-TT-07 forbids counting such mutants as caught.
     */
    private fun generateMutations(source: String): List<String> {
        val lines = source.lines()
        val mutations = mutableListOf<String>()
        fun emit(index: Int, mutatedLine: String) {
            if (mutatedLine != lines[index]) mutations += lines.toMutableList().also { it[index] = mutatedLine }.joinToString("\n")
        }
        for (i in lines.indices) {
            val line = lines[i]
            val trimmed = line.trim()
            if (trimmed.startsWith("//") || trimmed.startsWith("*") || trimmed.startsWith("import ")) continue
            if (trimmed.contains(" > ")) emit(i, line.replaceFirst(" > ", " <= "))
            if (trimmed.contains(" < ")) emit(i, line.replaceFirst(" < ", " >= "))
            if (trimmed.contains("&&")) emit(i, line.replaceFirst("&&", "||"))
            if (trimmed.contains("||")) emit(i, line.replaceFirst("||", "&&"))
            if (trimmed.contains("==") && !trimmed.contains("===")) emit(i, line.replaceFirst("==", "!="))
            if (trimmed.contains("!=") && !trimmed.contains("!==")) emit(i, line.replaceFirst("!=", "=="))
            if (trimmed.contains(" + ")) emit(i, line.replaceFirst(" + ", " - "))
            if (trimmed.contains(" - ")) emit(i, line.replaceFirst(" - ", " + "))
            if (trimmed.contains(" * ")) emit(i, line.replaceFirst(" * ", " / "))
            Regex("""\breturn\s+(true|false)\b""").find(line)?.let { m ->
                emit(i, line.replaceRange(m.groups[1]!!.range, if (m.groupValues[1] == "true") "false" else "true"))
            }
        }
        val unique = mutations.distinct()
        return if (unique.size > 10) unique.shuffled(random).take(10) else unique
    }

    /**
     * SD12-TT-07. Writes each behaviour-preserving variant of [sourceFiles] in place, runs
     * [testRunner], restores the original, and returns the share of variants the tests accept.
     * Null when no variant could be produced.
     */
    fun evaluateSpecificity(worktree: Path, testRunner: () -> Boolean, sourceFiles: List<Path>,
                            engine: MutationInjectionEngine = MutationInjectionEngine()): Double? {
        var judged = 0
        var accepted = 0
        for (file in sourceFiles) {
            val target = if (file.isAbsolute) file else worktree.resolve(file)
            if (!Files.isRegularFile(target)) continue
            val original = Files.readString(target)
            for (variant in engine.correctVariants(original)) {
                try {
                    Files.writeString(target, variant.source)
                    judged++
                    if (runCatching { testRunner() }.getOrDefault(false)) accepted++
                } finally {
                    Files.writeString(target, original)
                }
            }
        }
        return if (judged == 0) null else accepted.toDouble() / judged
    }

    /**
     * SD12-TT-07. Share of deliberately broken versions the check rejects. A mutant that does not
     * compile is excluded, never counted as caught. Returns null when no compiling mutant exists.
     */
    fun scoreSensitivity(mutants: List<Mutant>, check: (String) -> CheckOutcome): Double? {
        val judged = mutants.map { check(it.source) }.filter { it != CheckOutcome.DID_NOT_COMPILE }
        return if (judged.isEmpty()) null else judged.count { it == CheckOutcome.REJECTED }.toDouble() / judged.size
    }

    /** SD12-TT-07. Share of correct alternative versions the check accepts. */
    fun scoreSpecificity(variants: List<Mutant>, check: (String) -> CheckOutcome): Double? {
        val judged = variants.map { check(it.source) }.filter { it != CheckOutcome.DID_NOT_COMPILE }
        return if (judged.isEmpty()) null else judged.count { it == CheckOutcome.ACCEPTED }.toDouble() / judged.size
    }

    /** Both scores for one check; it may judge code only when both reach [JUDGING_THRESHOLD]. */
    fun quality(checkId: String, mutants: List<Mutant>, variants: List<Mutant>, check: (String) -> CheckOutcome): CheckQuality =
        CheckQuality(checkId, scoreSensitivity(mutants, check), scoreSpecificity(variants, check))

    companion object {
        const val JUDGING_THRESHOLD = 0.90
    }
}

enum class CheckOutcome { ACCEPTED, REJECTED, DID_NOT_COMPILE }

/** SD12-TT-07. Measured quality of one check. An unmeasured score never qualifies. */
data class CheckQuality(val checkId: String, val sensitivity: Double?, val specificity: Double?) {
    val mayJudge: Boolean
        get() = (sensitivity ?: 0.0) >= MutationTestingOracle.JUDGING_THRESHOLD &&
            (specificity ?: 0.0) >= MutationTestingOracle.JUDGING_THRESHOLD
}

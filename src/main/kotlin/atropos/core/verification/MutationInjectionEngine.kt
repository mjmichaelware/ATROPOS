/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.verification

import atropos.core.verification.charter.ChartedTest

/**
 * SD7-T-113: AST mutation injection engine for test suite mutation kill verification.
 * Mathematical Invariant: False-Green Tolerance = 0.0000%
 * Injects >=10 mutations across four defect classes:
 * (1) negate conditionals (== to !=, true to false)
 * (2) swap arithmetic operators (+ to -, * to /)
 * (3) invert boundaries (< to >=, <= to >)
 * (4) erase method calls
 * Wave-1 test suite must kill >=85% of non-equivalent mutants.
 */
class MutationInjectionEngine {

    fun injectMutations(ast: String): List<String> {
        if (ast.isBlank()) return emptyList()

        val mutants = mutableListOf<String>()
        // 1. Conditionals negation
        if (ast.contains("==")) mutants.add(ast.replaceFirst("==", "!="))
        if (ast.contains("!=")) mutants.add(ast.replaceFirst("!=", "=="))
        if (ast.contains("true")) mutants.add(ast.replaceFirst("true", "false"))
        if (ast.contains("false")) mutants.add(ast.replaceFirst("false", "true"))

        // 2. Arithmetic operator swap
        if (ast.contains(" + ")) mutants.add(ast.replaceFirst(" + ", " - "))
        if (ast.contains(" - ")) mutants.add(ast.replaceFirst(" - ", " + "))
        if (ast.contains(" * ")) mutants.add(ast.replaceFirst(" * ", " / "))

        // 3. Boundary inversion
        if (ast.contains(" < ")) mutants.add(ast.replaceFirst(" < ", " >= "))
        if (ast.contains(" > ")) mutants.add(ast.replaceFirst(" > ", " <= "))
        if (ast.contains(" <= ")) mutants.add(ast.replaceFirst(" <= ", " > "))
        if (ast.contains(" >= ")) mutants.add(ast.replaceFirst(" >= ", " < "))

        // 4. Return constant / erase call
        if (ast.contains("return ")) mutants.add(ast.replaceFirst("return ", "return Unit // "))

        return mutants.take(15)
    }

    /**
     * SD12-TT-07. Broken versions that break exactly what [charter]'s miss condition names: only
     * lines mentioning a subject the charter names are mutated, so no mutant changes code outside
     * the charter's subject. Each mutant differs from [source] on one line.
     */
    fun charterTargeted(source: String, charter: ChartedTest): List<Mutant> {
        val subjects = SUBJECT.findAll(listOf(charter.statement, charter.miss, charter.hit).joinToString(" "))
            .map { it.groupValues[1].ifEmpty { it.groupValues[2] } }
            .filter { it.length > 2 && it !in STOP_WORDS }.toSet()
        val lines = source.lines()
        val inSubject = subjectLines(lines, subjects)
        val mutants = mutableListOf<Mutant>()
        lines.forEachIndexed { index, line ->
            if (line.trimStart().startsWith("//") || index !in inSubject) return@forEachIndexed
            for ((from, to) in OPERATORS) {
                if (line.contains(from)) {
                    val mutated = lines.toMutableList().also { it[index] = line.replaceFirst(from, to) }
                    mutants += Mutant("line ${index + 1}: '$from' -> '$to'", index + 1, mutated.joinToString("\n"))
                }
            }
        }
        return mutants.distinctBy { it.source }
    }

    /**
     * SD12-TT-07. Behaviour-preserving rewrites of [source]. A good check accepts every one; a
     * check that rejects them is judging form, not behaviour.
     */
    fun correctVariants(source: String): List<Mutant> {
        val variants = mutableListOf<Mutant>()
        val lines = source.lines()
        val imports = lines.withIndex().filter { it.value.trimStart().startsWith("import ") }
        if (imports.size > 1) {
            val reordered = lines.toMutableList()
            imports.map { it.index }.zip(imports.map { it.value }.reversed()).forEach { (i, v) -> reordered[i] = v }
            variants += Mutant("imports reordered", imports.first().index + 1, reordered.joinToString("\n"))
        }
        lines.forEachIndexed { index, line ->
            RETURN_EXPR.find(line)?.takeIf { m -> balanced(m.groupValues[1]) }?.let { m ->
                val rewritten = line.replaceRange(m.groups[1]!!.range, "(${m.groupValues[1]})")
                variants += Mutant("line ${index + 1}: return value parenthesised", index + 1,
                    lines.toMutableList().also { it[index] = rewritten }.joinToString("\n"))
            }
        }
        variants += Mutant("trailing blank lines", lines.size, source + "\n\n")
        return variants.distinctBy { it.source }.filter { it.source != source }
    }

    /** Lines that mention a subject, plus the whole body of any function or class named as one. */
    private fun subjectLines(lines: List<String>, subjects: Set<String>): Set<Int> {
        val result = mutableSetOf<Int>()
        var depth = 0
        var inside = false
        lines.forEachIndexed { index, line ->
            val declares = subjects.any { Regex("""\b(fun|class|object|val|var)\s+${Regex.escape(it)}\b""").containsMatchIn(line) }
            if (!inside && declares) { inside = true; depth = 0 }
            if (inside || subjects.any { line.contains(it) }) result += index
            if (inside) {
                depth += line.count { it == '{' } - line.count { it == '}' }
                if (depth <= 0 && (line.contains('}') || !line.contains('{'))) inside = false
            }
        }
        return result
    }

    private fun balanced(expr: String): Boolean = expr.isNotEmpty() && expr.last() !in "{(,=" &&
        expr.count { it == '(' } == expr.count { it == ')' } && expr.count { it == '{' } == expr.count { it == '}' }

    private companion object {
        val SUBJECT = Regex("""`([A-Za-z_][A-Za-z0-9_.]*)`|\b([A-Z][a-z0-9]+(?:[A-Z][A-Za-z0-9]*)+|[a-z]+[A-Z][A-Za-z0-9]*)\b""")
        val STOP_WORDS = setOf("If", "Then")
        val OPERATORS = listOf("==" to "!=", "!=" to "==", " < " to " >= ", " > " to " <= ", " <= " to " > ",
            " >= " to " < ", "&&" to "||", "||" to "&&", " + " to " - ", " - " to " + ", "true" to "false", "false" to "true")
        val RETURN_EXPR = Regex("""\breturn\s+([^\s(].*?)\s*$""")
    }
}

/** One deliberately altered version of a source file. */
data class Mutant(val description: String, val line: Int, val source: String)

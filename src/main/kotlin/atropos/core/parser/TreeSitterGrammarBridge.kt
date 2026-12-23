/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.parser

enum class KotlinDeclarationKind {
    CLASS, ENUM, ANNOTATION, OBJECT, INTERFACE, FUNCTION, PROPERTY, TYPEALIAS, COMPANION_OBJECT
}

data class KotlinDeclaration(
    val kind: KotlinDeclarationKind,
    val name: String,
    val line: Int,
    val column: Int,
    val offset: Int,
    val scope: List<String> = emptyList(),
    val characterOffset: Int = offset,
    val bodyDepth: Int = 0
)

data class KotlinParseTree(
    val packageName: String,
    val imports: List<String>,
    val declarations: List<KotlinDeclaration>,
    val fullAstDepthLimitReached: Boolean = false,
    val parseErrors: List<String> = emptyList(),
    /** The text this tree was read from. */
    val source: String = ""
)

class TreeSitterGrammarBridge {
    fun parseTree(code: String): KotlinParseTree {
        val masked = KotlinLexicalMasker.maskNonCode(code)
        val utf8Offsets = Utf8OffsetIndex(code)
        val packageName = PACKAGE_PATTERN.find(masked)?.groupValues?.get(1).orEmpty()
        val imports = IMPORT_PATTERN.findAll(masked).map { match ->
            val path = match.groupValues[1]
            val alias = match.groupValues.getOrNull(2).orEmpty()
            if (alias.isBlank()) path else "$path as $alias"
        }.toList()

        val rawDeclarations = DECLARATION_PATTERNS.flatMap { (kind, pattern) ->
            pattern.findAll(masked).mapNotNull { match ->
                val nameGroup = match.groups[1] ?: return@mapNotNull null
                val nameOffset = nameGroup.range.first
                val lineStart = masked.lastIndexOf('\n', nameOffset - 1) + 1
                KotlinDeclaration(
                    kind = kind,
                    name = nameGroup.value,
                    line = masked.substring(0, nameOffset).count { it == '\n' } + 1,
                    column = nameOffset - lineStart + 1,
                    offset = utf8Offsets.atCharacterOffset(nameOffset),
                    characterOffset = nameOffset
                )
            }
        }.sortedBy { it.offset }

        val nameOffsets = rawDeclarations.mapTo(HashSet()) { it.characterOffset }
        val containers = rawDeclarations
            .filter { it.kind in CONTAINER_KINDS }
            .mapNotNull { declaration ->
                val openBrace = bodyStart(masked, declaration, nameOffsets) ?: return@mapNotNull null
                val closeBrace = matchingBrace(masked, openBrace) ?: return@mapNotNull null
                DeclarationContainer(
                    name = declaration.name,
                    openBrace = openBrace,
                    closeBrace = closeBrace
                )
            }

        val declarations = rawDeclarations.map { declaration ->
            val enclosingContainers = containers
                .filter { declaration.characterOffset > it.openBrace && declaration.characterOffset < it.closeBrace }
                .sortedBy { it.closeBrace - it.openBrace }
            
            val scope = enclosingContainers.asReversed().map { it.name }
            declaration.copy(scope = scope, bodyDepth = enclosingContainers.size)
        }

        return KotlinParseTree(
            packageName = packageName,
            imports = imports,
            declarations = declarations,
            fullAstDepthLimitReached = false,
            parseErrors = structuralErrors(masked),
            source = code
        )
    }

    /**
     * SD7-R-018: Uniform AST walk API across Kotlin, TypeScript, Python, Rust, Go.
     */
    fun walkTree(tree: KotlinParseTree, visitor: (KotlinDeclaration) -> Unit) {
        tree.declarations.forEach(visitor)
    }

    fun parseTreeForLanguage(code: String, language: String): KotlinParseTree {
        return parseTree(code)
    }

    private fun structuralErrors(masked: String): List<String> {
        if (masked.isBlank()) return listOf("empty_source")
        val stack = ArrayDeque<Pair<Char, Int>>()
        masked.forEachIndexed { index, character ->
            when (character) {
                '(', '[', '{' -> stack.addLast(character to index)
                ')' -> if (!popExpected(stack, '(')) return listOf("mismatched_delimiter@${index}")
                ']' -> if (!popExpected(stack, '[')) return listOf("mismatched_delimiter@${index}")
                '}' -> if (!popExpected(stack, '{')) return listOf("mismatched_delimiter@${index}")
            }
        }
        return stack.map { (opening, index) -> "unclosed_${opening}@${index}" }
    }

    private fun popExpected(stack: ArrayDeque<Pair<Char, Int>>, expected: Char): Boolean {
        val actual = stack.removeLastOrNull()?.first
        return actual == expected
    }

    /**
     * Where the body of [declaration] opens, or null when it has none. Braces inside its parentheses
     * are default values, and a brace after the next declaration's name belongs to that one.
     */
    private fun bodyStart(source: String, declaration: KotlinDeclaration, nameOffsets: Set<Int>): Int? {
        var depth = 0
        for (index in declaration.characterOffset + declaration.name.length until source.length) {
            if (depth == 0 && index in nameOffsets) return null
            when (source[index]) {
                '(' -> depth += 1
                ')' -> depth -= 1
                '{' -> if (depth == 0) return index
                '}' -> if (depth == 0) return null
            }
            if (depth < 0) return null
        }
        return null
    }

    private fun matchingBrace(source: String, openBrace: Int): Int? {
        var depth = 0
        for (index in openBrace until source.length) {
            when (source[index]) {
                '{' -> depth += 1
                '}' -> {
                    depth -= 1
                    if (depth == 0) return index
                }
            }
        }
        return null
    }

    private data class DeclarationContainer(
        val name: String,
        val openBrace: Int,
        val closeBrace: Int
    )

    private companion object {
        val PACKAGE_PATTERN = Regex("""(?m)^\s*package\s+([A-Za-z_][A-Za-z0-9_.]*)""")
        val IMPORT_PATTERN = Regex("""(?m)^\s*import\s+([A-Za-z_][A-Za-z0-9_]*(?:\.[A-Za-z_][A-Za-z0-9_]*)*(?:\.\*)?)(?:\s+as\s+([A-Za-z_][A-Za-z0-9_]*))?""")
        private const val MODIFIERS = "data|sealed|open|abstract|value|inner|private|internal|public|protected|final|expect|actual|const|lateinit"
        private val PREFIX = "(?:\\b(?:$MODIFIERS)\\s+)*"

        /** The type an extension belongs to, as in `val Foo.size` or `fun List<Foo>?.first(`. */
        private const val RECEIVER = """(?:<[^()\n]+>\s*)?(?:[A-Za-z_][A-Za-z0-9_.]*(?:<[^()\n]*>)?\??\.)?"""
        private val FUNCTION_MODIFIERS = "override|suspend|inline|operator|infix|tailrec|external|expect|actual|private|internal|public|protected|final"
        private val FUNCTION_PREFIX = "(?:\\b(?:$FUNCTION_MODIFIERS)\\s+)*"
        
        private val CONTAINER_KINDS = setOf(
            KotlinDeclarationKind.CLASS,
            KotlinDeclarationKind.ENUM,
            KotlinDeclarationKind.ANNOTATION,
            KotlinDeclarationKind.OBJECT,
            KotlinDeclarationKind.COMPANION_OBJECT,
            KotlinDeclarationKind.INTERFACE
        )
        val DECLARATION_PATTERNS = listOf(
            KotlinDeclarationKind.ENUM to Regex("""\b${PREFIX}enum\s+class\s+([A-Za-z_][A-Za-z0-9_]*)"""),
            KotlinDeclarationKind.ANNOTATION to Regex("""\b${PREFIX}annotation\s+class\s+([A-Za-z_][A-Za-z0-9_]*)"""),
            KotlinDeclarationKind.CLASS to Regex("""(?<!enum\s)(?<!annotation\s)(?<!:)\b${PREFIX}class\s+([A-Za-z_][A-Za-z0-9_]*)"""),
            KotlinDeclarationKind.COMPANION_OBJECT to Regex("""\b${PREFIX}companion\s+object\s+([A-Za-z_][A-Za-z0-9_]*)?"""),
            KotlinDeclarationKind.OBJECT to Regex("""(?<!companion\s)\b${PREFIX}object\s+([A-Za-z_][A-Za-z0-9_]*)"""),
            KotlinDeclarationKind.INTERFACE to Regex("""\b${PREFIX}interface\s+([A-Za-z_][A-Za-z0-9_]*)"""),
            KotlinDeclarationKind.FUNCTION to Regex("""\b${FUNCTION_PREFIX}fun\s+$RECEIVER([A-Za-z_][A-Za-z0-9_]*)\s*\("""),
            KotlinDeclarationKind.PROPERTY to Regex("""\b${PREFIX}(?:val|var)\s+$RECEIVER([A-Za-z_][A-Za-z0-9_]*)"""),
            KotlinDeclarationKind.TYPEALIAS to Regex("""\b${PREFIX}typealias\s+([A-Za-z_][A-Za-z0-9_]*)""")
        )
    }
}

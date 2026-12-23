/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.synthesis

import atropos.core.dopamine.ProviderDopamineRewardTracker
import atropos.core.factory.ProjectLanguage
import atropos.core.parser.DeclarationExtent
import atropos.core.parser.KotlinParseTree
import atropos.core.parser.TreeSitterGrammarBridge
import atropos.core.provider.AdversarialResponseNormalizer
import atropos.core.util.CodeFenceExtractor

class PayloadLanguageMismatchException(
    val detectedExtension: String,
    val expectedExtensions: Set<String>,
    override val message: String
) : RuntimeException(message)

/**
 * Pre-parser Interceptor: Verifies that returned file extensions match the active ProjectLanguageLayout
 * before attempting to parse into an AST. If a mismatch is detected (e.g. .py in TypeScript sandbox),
 * intercepts it, records a Dopamine penalty (AST_SYNTAX_OR_PATCH_FAILURE), and rejects the payload.
 */
object PreParserInterceptor {
    fun validate(
        rawResponse: String,
        language: ProjectLanguage,
        provider: String = "unknown",
        dopamineTracker: ProviderDopamineRewardTracker = ProviderDopamineRewardTracker.SHARED
    ) {
        val normalizer = AdversarialResponseNormalizer()
        val extraction = normalizer.extractAndNormalize(rawResponse)
        val validExtensions = when (language) {
            ProjectLanguage.TYPESCRIPT -> setOf("ts", "tsx", "js", "jsx", "json", "mjs", "cjs", "css", "html", "md")
            ProjectLanguage.PYTHON -> setOf("py", "toml", "txt", "cfg", "ini", "yaml", "yml", "json", "md")
            ProjectLanguage.KOTLIN -> setOf("kt", "kts", "gradle", "properties", "xml", "json", "md")
            ProjectLanguage.JAVA -> setOf("java", "xml", "properties", "json", "md")
            ProjectLanguage.GO -> setOf("go", "mod", "sum", "json", "md")
            ProjectLanguage.RUST -> setOf("rs", "toml", "json", "md")
            else -> emptySet()
        }

        for (file in extraction.files) {
            val ext = file.relativePath.substringAfterLast('.', "").lowercase()
            if (ext.isNotBlank() && validExtensions.isNotEmpty() && ext !in validExtensions) {
                val detail = "Model hallucinated file '${file.relativePath}' with extension '.$ext' which violates active ${language.displayName} project layout (valid: ${validExtensions.joinToString()})"
                dopamineTracker.recordFailure(
                    provider = provider,
                    action = "repair.ast",
                    errorType = "AST_SYNTAX_OR_PATCH_FAILURE",
                    exactMistake = detail
                )
                throw PayloadLanguageMismatchException(
                    detectedExtension = ext,
                    expectedExtensions = validExtensions,
                    message = detail
                )
            }
        }
    }
}

/**
 * SD7-T-012: AST surgical patcher replacing only the failing statement/scope.
 * Mathematical Invariant: Territory(P_r) ∩ Territory(P_s) = ∅
 * Full-file rewrites banned during Wave-3 repair; constrains repair to AST scope.
 */
class AstSurgicalPatcher(
    private val dopamineTracker: ProviderDopamineRewardTracker = ProviderDopamineRewardTracker.SHARED
) {

    fun interceptPreParser(
        rawResponse: String,
        language: ProjectLanguage,
        provider: String = "unknown"
    ) {
        PreParserInterceptor.validate(rawResponse, language, provider, dopamineTracker)
    }

    /**
     * The source of [tree] with the declaration [diagnosticScope] exchanged for [replacement] and
     * nothing else changed. The scope is a name, or `Outer.inner` where a name occurs more than once.
     * Annotations and comments above the declaration stay, so [replacement] starts with its modifiers.
     *
     * Refuses a scope that is missing or ambiguous, and a replacement that is something else than
     * that one declaration: a whole file, a different name, or broken code.
     */
    fun spliceNode(tree: KotlinParseTree, diagnosticScope: String, replacement: String): String {
        val named = tree.declarations.filter { declaration ->
            val path = (declaration.scope + declaration.name).joinToString(".")
            path == diagnosticScope || path.endsWith(".$diagnosticScope")
        }
        require(named.isNotEmpty()) { "'$diagnosticScope' is not declared here" }
        require(named.size == 1) { "'$diagnosticScope' is declared ${named.size} times here" }
        val target = named.single()

        val sent = CodeFenceExtractor.cleanCodeFences(replacement).trim()
        val sentTree = parser.parseTree(sent)
        require(sentTree.packageName.isEmpty() && sentTree.imports.isEmpty()) { "a whole file was sent, not the declaration '$diagnosticScope'" }
        val declared = requireNotNull(sentTree.declarations.firstOrNull()) { "what was sent declares nothing" }
        require(declared.name == target.name && declared.kind == target.kind) { "what was sent does not declare '${target.name}'" }
        require(DeclarationExtent.of(sent, declared.characterOffset) == sent.indices) { "more was sent than the declaration '${target.name}' itself" }

        val extent = DeclarationExtent.of(tree.source, target.characterOffset)
        val patched = tree.source.replaceRange(extent, sent)
        val broken = parser.parseTree(patched).parseErrors - tree.parseErrors.toSet()
        require(broken.isEmpty()) { "the file would be broken: ${broken.joinToString()}" }
        return patched
    }

    private companion object {
        val parser = TreeSitterGrammarBridge()
    }
}

package io.pfaulabs.kotachi.semantic

import com.intellij.psi.PsiComment
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiRecursiveElementWalkingVisitor
import com.intellij.psi.PsiWhiteSpace
import org.jetbrains.kotlin.kdoc.psi.api.KDoc
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtNamedFunction
import java.security.MessageDigest
import java.util.HexFormat
import java.util.IdentityHashMap
import java.util.TreeMap

/** A body shorter than this says too little to call two of them copies. */
private const val MIN_TOKENS = 20

private const val DIGEST_BYTES = 16

/** Computes [Decl.body] from what the reference pass resolved in the same file. */
internal class BodyDigester {
    private val targets = IdentityHashMap<PsiElement, String>() // determinism: lookup only

    fun startFile() {
        targets.clear()
    }

    fun record(element: KtElement, target: String) {
        targets.putIfAbsent(element, target)
    }

    fun digest(function: KtNamedFunction, key: String): BodyDigest? {
        val body = function.bodyExpression ?: return null
        val locals = TreeMap<String, String>()
        val tokens = ArrayList<String>()
        listOfNotNull(function.receiverTypeReference, function.valueParameterList, function.typeReference, body)
            .forEach { part ->
                tokens += "|"
                part.accept(tokenCollector(key, locals, tokens))
            }
        if (tokens.size < MIN_TOKENS) {
            return null
        }

        val digest = MessageDigest.getInstance("SHA-256")
            .digest(tokens.joinToString("\u0000").toByteArray(Charsets.UTF_8))
        return BodyDigest(HexFormat.of().formatHex(digest, 0, DIGEST_BYTES), tokens.size)
    }

    private fun tokenCollector(key: String, locals: MutableMap<String, String>, tokens: MutableList<String>) =
        object : PsiRecursiveElementWalkingVisitor() {
            override fun visitElement(element: PsiElement) {
                when {
                    element is PsiWhiteSpace || element is PsiComment || element is KDoc -> return
                    element.firstChild == null -> tokens += tokenOf(element, key, locals)
                    else -> super.visitElement(element)
                }
            }
        }

    private fun tokenOf(leaf: PsiElement, key: String, locals: MutableMap<String, String>): String {
        if (leaf.node.elementType != KtTokens.IDENTIFIER) {
            return leaf.text
        }

        return when (val target = targets[leaf.parent]) {
            // A parameter, a local, or `it`; two bodies that differ in a name nothing resolves stay apart.
            null -> locals.getOrPut(leaf.text) { "local${locals.size}" }

            key -> "self"

            else -> target
        }
    }
}

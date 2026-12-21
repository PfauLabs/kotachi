package io.pfaulabs.kotachi.semantic

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.symbols.KaEnumEntrySymbol
import org.jetbrains.kotlin.idea.references.mainReference
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtConstantExpression
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtParenthesizedExpression
import org.jetbrains.kotlin.psi.KtPrefixExpression
import org.jetbrains.kotlin.psi.KtPsiUtil
import org.jetbrains.kotlin.psi.KtSafeQualifiedExpression
import org.jetbrains.kotlin.psi.KtStringTemplateExpression
import org.jetbrains.kotlin.psi.KtWhenConditionWithExpression
import org.jetbrains.kotlin.psi.KtWhenExpression
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType

internal val EQUALITY_TOKENS = setOf(KtTokens.EQEQ, KtTokens.EXCLEQ, KtTokens.EQEQEQ, KtTokens.EXCLEQEQEQ)
private val LOGIC_TOKENS = setOf(KtTokens.ANDAND, KtTokens.OROR)
private val LITERALS = setOf("true", "false", "null")
private val EMPTY_FACTORIES = setOf("emptyList", "emptyMap", "emptySet", "listOf", "mapOf", "setOf")
private val EMPTINESS_CHECKS = setOf("isBlank", "isEmpty", "isNotBlank", "isNotEmpty", "isNullOrBlank", "isNullOrEmpty")

/** [Arg.constant]: a literal, an empty text or collection, or an enum entry's qualified name. */
internal fun KaSession.constantOf(expression: KtExpression): String? =
    when (val bare = KtPsiUtil.safeDeparenthesize(expression)) {
        is KtConstantExpression -> bare.text.takeIf { it in LITERALS }
        is KtStringTemplateExpression -> bare.text.takeIf { bare.entries.isEmpty() }
        is KtCallExpression -> emptyCollection(bare)
        is KtDotQualifiedExpression -> enumEntry(bare.selectorExpression)
        else -> enumEntry(bare)
    }

private fun emptyCollection(call: KtCallExpression): String? {
    val name = (call.calleeExpression as? KtNameReferenceExpression)?.getReferencedName()
    return if (name != null && name in EMPTY_FACTORIES && call.valueArguments.isEmpty()) "$name()" else null
}

private fun KaSession.enumEntry(expression: KtExpression?): String? {
    val entry = (expression as? KtNameReferenceExpression)?.mainReference?.resolveToSymbol() as? KaEnumEntrySymbol
    return entry?.callableId?.asSingleFqName()?.asString()
}

/** [Param.branch]: the first expression in [body] whose outcome [parameter] alone selects a branch by. */
internal fun KaSession.branchOn(parameter: KtParameter, body: KtElement): KtExpression? {
    val name = parameter.name ?: return null
    return PsiTreeUtil.collectElementsOfType(body, KtNameReferenceExpression::class.java)
        .filter { it.getReferencedName() == name && selectsBranch(it) }
        .sortedBy { it.textOffset }
        .firstOrNull { it.mainReference.resolveToSymbol()?.psi == parameter }
}

private fun KaSession.selectsBranch(name: KtNameReferenceExpression): Boolean {
    var current: PsiElement = name
    while (true) {
        val parent = current.parent
        current = when {
            parent is KtParenthesizedExpression -> parent

            parent is KtPrefixExpression && parent.operationToken == KtTokens.EXCL -> parent

            parent is KtDotQualifiedExpression && isEmptinessCheck(parent, current) -> parent

            parent is KtSafeQualifiedExpression -> return parent.receiverExpression == current

            parent is KtWhenExpression -> return parent.subjectExpression == current

            // `when { bold -> ... }`; in `when (x) { bold -> ... }` the subject selects the branch too.
            parent is KtWhenConditionWithExpression ->
                return parent.getStrictParentOfType<KtWhenExpression>()?.subjectExpression == null

            parent is KtBinaryExpression -> return branchesByOperator(parent, current)

            else -> return parent.node.elementType == KtNodeTypes.CONDITION
        }
    }
}

/** `text.isNotBlank()`, which has one answer for a text that is always empty. */
private fun isEmptinessCheck(check: KtDotQualifiedExpression, receiver: PsiElement): Boolean {
    val callee = (check.selectorExpression as? KtCallExpression)?.calleeExpression as? KtNameReferenceExpression
    return check.receiverExpression == receiver && callee?.getReferencedName() in EMPTINESS_CHECKS
}

private fun KaSession.branchesByOperator(binary: KtBinaryExpression, operand: PsiElement): Boolean {
    val token = binary.operationToken
    if (token in EQUALITY_TOKENS) {
        // `kind == wanted` has two outcomes for one `wanted`.
        val other = if (binary.left == operand) binary.right else binary.left
        return other != null && (constantOf(other) != null || other is KtConstantExpression)
    }

    return token in LOGIC_TOKENS || (token == KtTokens.ELVIS && binary.left == operand)
}

/** The code that sees the parameters of a function or a primary constructor. */
internal fun bodyOf(element: KtDeclaration): KtElement? = when (element) {
    is KtNamedFunction -> element.bodyExpression
    is KtClass -> element.body
    else -> null
}

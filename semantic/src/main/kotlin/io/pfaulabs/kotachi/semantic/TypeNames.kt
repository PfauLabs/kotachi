package io.pfaulabs.kotachi.semantic

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.symbols.KaCallableSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaClassInitializerSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaClassifierSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaDeclarationSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaDestructuringDeclarationSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaFunctionSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaScriptSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaSymbolModality
import org.jetbrains.kotlin.analysis.api.symbols.KaSymbolVisibility
import org.jetbrains.kotlin.analysis.api.symbols.KaTypeParameterSymbol
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClassLiteralExpression
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtIsExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtParenthesizedExpression
import org.jetbrains.kotlin.psi.KtSimpleNameExpression
import org.jetbrains.kotlin.psi.KtTypeArgumentList
import org.jetbrains.kotlin.psi.KtTypeElement
import org.jetbrains.kotlin.psi.KtTypeReference
import org.jetbrains.kotlin.psi.KtUserType
import org.jetbrains.kotlin.psi.KtWhenConditionIsPattern
import org.jetbrains.kotlin.psi.KtWhenConditionWithExpression
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType

/** How code names a type or an object, when it does not take its value: see [Ref.flags]. */
internal fun typeNameFlags(name: KtSimpleNameExpression, kind: RefKind): List<String> {
    if (kind != RefKind.READ && kind != RefKind.TYPE) {
        return emptyList()
    }

    val inLiteral = kind == RefKind.READ && name.getStrictParentOfType<KtClassLiteralExpression>() != null
    return listOfNotNull(
        "matched".takeIf { isOnlyMatched(name) },
        "class-literal".takeIf { inLiteral },
        "type-argument".takeIf { kind == RefKind.TYPE && isCallTypeArgument(name) },
    )
}

/** `Page` in `decode<Page>(text)` and in `decode<List<Page>>(text)`. */
private fun isCallTypeArgument(name: KtSimpleNameExpression): Boolean {
    var list = name.getStrictParentOfType<KtTypeArgumentList>()
    while (list != null && list.parent !is KtCallExpression) {
        list = list.getStrictParentOfType<KtTypeArgumentList>()
    }

    return list != null
}

/** The name is a type or an object that a value is compared with: `is X`, `X ->`, `== X`. It produces no `X`. */
private fun isOnlyMatched(name: KtSimpleNameExpression): Boolean {
    var current: PsiElement = name
    // The last part of a qualified name, `Outer.X`; `Outer` itself and `X.member` are not matched.
    while (true) {
        val parent = current.parent
        val wraps = when (parent) {
            is KtDotQualifiedExpression -> parent.selectorExpression == current
            is KtUserType -> parent.referenceExpression == current
            is KtTypeReference, is KtTypeElement, is KtParenthesizedExpression -> true
            else -> false
        }
        if (!wraps) {
            return when (parent) {
                is KtIsExpression, is KtWhenConditionIsPattern, is KtWhenConditionWithExpression -> true
                is KtBinaryExpression -> parent.operationToken in EQUALITY_TOKENS
                else -> false
            }
        }

        current = parent
    }
}

/** `T::class` in a function with a `reified T`. */
internal fun readsTypeArgument(function: KtNamedFunction): Boolean {
    val reified = function.typeParameters.filter { it.hasModifier(KtTokens.REIFIED_KEYWORD) }.mapNotNull { it.name }
    return reified.isNotEmpty() &&
        PsiTreeUtil.findChildrenOfType(function, KtClassLiteralExpression::class.java)
            .any { it.receiverExpression?.text in reified }
}

/** The types that a type argument has to be, `A&B`; empty when any does. */
internal fun KaSession.boundsOf(parameter: KaTypeParameterSymbol): String =
    parameter.upperBounds.map { renderType(it) }.filter { it != "kotlin.Any?" }.joinToString("&")

/** `<T:kotlin.Any>[kotlin.String](kotlin.Int)`: what tells overloads apart. */
internal fun KaSession.signatureOf(symbol: KaDeclarationSymbol): String = when (symbol) {
    is KaFunctionSymbol -> {
        val typeParameters =
            symbol.typeParameters.takeIf { it.isNotEmpty() }?.joinToString(",", "<", ">") { parameter ->
                val bounds = boundsOf(parameter)
                if (bounds.isEmpty()) parameter.name.asString() else "${parameter.name.asString()}:$bounds"
            }.orEmpty()
        val receiver = symbol.receiverParameter?.returnType?.let { "[${renderType(it)}]" }.orEmpty()
        val params = symbol.valueParameters.joinToString(",") {
            (if (it.isVararg) "vararg " else "") + renderType(it.returnType)
        }
        "$typeParameters$receiver($params)"
    }

    is KaCallableSymbol -> symbol.receiverParameter?.returnType?.let { "[${renderType(it)}]" }.orEmpty()

    is KaClassifierSymbol,
    is KaClassInitializerSymbol,
    is KaDestructuringDeclarationSymbol,
    is KaScriptSymbol,
    -> ""
}

/** `allopen` opens the private members of a Spring class too, and nothing can override them. */
internal val KaDeclarationSymbol.ownModality: KaSymbolModality
    get() = if (visibility == KaSymbolVisibility.PRIVATE) KaSymbolModality.FINAL else modality

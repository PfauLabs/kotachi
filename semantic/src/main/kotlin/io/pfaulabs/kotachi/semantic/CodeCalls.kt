package io.pfaulabs.kotachi.semantic

import com.intellij.psi.PsiElement
import org.jetbrains.kotlin.analysis.api.resolution.KaExplicitReceiverValue
import org.jetbrains.kotlin.analysis.api.resolution.KaFunctionCall
import org.jetbrains.kotlin.analysis.api.resolution.KaImplicitReceiverValue
import org.jetbrains.kotlin.analysis.api.resolution.KaReceiverValue
import org.jetbrains.kotlin.analysis.api.resolution.KaSimpleCall
import org.jetbrains.kotlin.analysis.api.resolution.KaSmartCastedReceiverValue
import org.jetbrains.kotlin.analysis.api.resolution.successfulFunctionCallOrNull
import org.jetbrains.kotlin.analysis.api.resolution.successfulVariableAccessCall
import org.jetbrains.kotlin.analysis.api.resolution.symbol
import org.jetbrains.kotlin.analysis.api.symbols.KaClassLikeSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaClassSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaConstructorSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaEnumEntrySymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaFunctionSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaNamedFunctionSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaReceiverParameterSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaTypeParameterSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaVariableSymbol
import org.jetbrains.kotlin.analysis.api.types.KaType
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtSafeQualifiedExpression
import org.jetbrains.kotlin.psi.KtSimpleNameExpression
import org.jetbrains.kotlin.psi.KtThisExpression

internal fun FunctionReader.qualified(element: KtQualifiedExpression): Boolean {
    when (val selector = element.selectorExpression) {
        is KtCallExpression -> call(selector, element)
        is KtSimpleNameExpression -> name(selector, element)
        else -> return false
    }
    return true
}

internal fun safe(whole: KtQualifiedExpression?): String = if (whole is KtSafeQualifiedExpression) "?." else ""

/** `f(x)`, or `a.f(x)` as [whole]. */
internal fun FunctionReader.call(element: KtCallExpression, whole: KtQualifiedExpression?) {
    val call = with(session) { element.resolveToCall()?.successfulFunctionCallOrNull() }
    val callee = element.calleeExpression
    val symbol = callee?.let { names.symbolOf(it) }
    val at = whole ?: element
    val arguments = element.typeArguments.map { it.typeReference } + element.valueArguments
    val isNamed = symbol is KaFunctionSymbol || symbol is KaClassLikeSymbol
    if (call != null && isNamed && localOf(symbol) == null) {
        namedCall(call, at, safe(whole), arguments)
        return
    }

    // A value or a local function that is called.
    val label = safe(whole) + if (call == null) "unresolved" else "invoke"
    builder.node(CodeKind.CALL, label, at, builder.typeOf(at)) {
        (callee as? KtSimpleNameExpression)?.let { name(it, whole) } ?: readAll(listOf(callee))
        readAll(arguments)
    }
}

private fun FunctionReader.namedCall(
    call: KaFunctionCall<*>,
    at: KtExpression,
    sign: String,
    arguments: List<PsiElement?>,
) {
    val created = (call.symbol as? KaConstructorSymbol)?.let { names.classOf(it) }
    val name = (call.symbol as? KaNamedFunctionSymbol)?.name?.asString().orEmpty()
    val key = sign + (names.keyOf(created ?: call.symbol) ?: (Code.UNNAMED + name))
    builder.node(if (created != null) CodeKind.NEW else CodeKind.CALL, key, at, builder.typeOf(at)) {
        receivers(call, at)
        readAll(arguments)
    }
}

/** What the call or the read of a property is made on, in the order it runs. */
internal fun FunctionReader.receivers(call: KaSimpleCall<*, *>, at: PsiElement) =
    listOfNotNull(call.dispatchReceiver, call.extensionReceiver).forEach { receiver(it, at) }

internal fun FunctionReader.receiver(value: KaReceiverValue, at: PsiElement) {
    when (value) {
        is KaExplicitReceiverValue -> read(value.expression)
        is KaSmartCastedReceiverValue -> receiver(value.original, at)
        is KaImplicitReceiverValue -> instance(value.symbol, value.type, at.firstChild ?: at)
    }
}

/** The `this` that [symbol] stands for: of the class, the function or a lambda. */
private fun FunctionReader.instance(symbol: KaSymbol, type: KaType?, at: PsiElement) {
    val owner = (symbol as? KaReceiverParameterSymbol)?.owningCallableSymbol?.psi
    val local = owner?.let { builder.receiverOf(it) }
    if (local != null) {
        builder.local(CodeKind.LOCAL, "", at, CodeLocal(local, type))
    } else {
        val key = (symbol as? KaClassSymbol)?.let { names.keyOf(it) } ?: Code.UNNAMED
        builder.node(CodeKind.THIS, key, at, type)
    }
}

internal fun FunctionReader.thisExpression(element: KtThisExpression): Boolean {
    val symbol = names.symbolOf(element.instanceReference) ?: return false
    instance(symbol, builder.typeOf(element), element)
    return true
}

internal fun FunctionReader.localOf(symbol: KaSymbol): Int? = names.ownerOf(symbol)?.let { builder.localOf(it) }

/** `x`, or `a.x` as [whole]. */
internal fun FunctionReader.name(element: KtSimpleNameExpression, whole: KtQualifiedExpression?) {
    val at = whole ?: element
    val symbol = names.symbolOf(element)
    val local = symbol?.let { localOf(it) }
    val key = symbol?.let { names.keyOf(it) }
    when {
        local != null -> builder.local(CodeKind.LOCAL, "", at, CodeLocal(local, builder.typeOf(at)))

        symbol is KaTypeParameterSymbol ->
            builder.node(CodeKind.TYPE, builder.normalized(symbol.name.asString()), at)

        key == null -> node(CodeKind.OTHER, Code.UNNAMED + element.text, at, listOf(whole?.receiverExpression))

        symbol is KaEnumEntrySymbol -> node(CodeKind.CONSTANT, key, at)

        symbol is KaClassLikeSymbol -> className(symbol, key, at)

        symbol is KaVariableSymbol -> {
            val access = with(session) { element.resolveToCall()?.successfulVariableAccessCall() }
            val kind = names.kindOf(symbol)
            builder.node(kind, safe(whole) + key, at, builder.typeOf(at)) {
                access?.takeIf { kind != CodeKind.CONSTANT }?.let { receivers(it, at) }
            }
        }

        else -> node(CodeKind.OTHER, "reference $key", at)
    }
}

internal fun FunctionReader.className(symbol: KaClassLikeSymbol, key: String, at: KtExpression) {
    val isObject = (symbol as? KaClassSymbol)?.classKind?.isObject == true
    val label = if (isObject) key else symbol.classId?.asFqNameString() ?: key
    node(if (isObject) CodeKind.CONSTANT else CodeKind.TYPE, label, at)
}

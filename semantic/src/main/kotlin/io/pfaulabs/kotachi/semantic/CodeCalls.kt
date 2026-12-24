package io.pfaulabs.kotachi.semantic

import com.intellij.psi.PsiElement
import com.intellij.psi.util.isAncestor
import org.jetbrains.kotlin.analysis.api.resolution.KaExplicitReceiverValue
import org.jetbrains.kotlin.analysis.api.resolution.KaFunctionCall
import org.jetbrains.kotlin.analysis.api.resolution.KaImplicitReceiverValue
import org.jetbrains.kotlin.analysis.api.resolution.KaReceiverValue
import org.jetbrains.kotlin.analysis.api.resolution.KaSimpleCall
import org.jetbrains.kotlin.analysis.api.resolution.KaSmartCastedReceiverValue
import org.jetbrains.kotlin.analysis.api.resolution.successfulFunctionCallOrNull
import org.jetbrains.kotlin.analysis.api.resolution.symbol
import org.jetbrains.kotlin.analysis.api.symbols.KaCallableSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaClassKind
import org.jetbrains.kotlin.analysis.api.symbols.KaClassLikeSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaClassSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaConstructorSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaFunctionSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaNamedClassSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaNamedFunctionSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaReceiverParameterSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaSymbol
import org.jetbrains.kotlin.analysis.api.types.KaType
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtSafeQualifiedExpression
import org.jetbrains.kotlin.psi.KtSimpleNameExpression
import org.jetbrains.kotlin.psi.KtThisExpression
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType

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
    if (call != null && isNamed && localOf(symbol, whole) == null) {
        namedCall(call, at, safe(whole), arguments)
        return
    }

    // A value or a local function that is called.
    val label = safe(whole) + if (call == null) "unresolved" else "invoke " + names.keyOf(call.symbol).orEmpty()
    builder.node(CodeKind.CALL, label, at, builder.typeOf(at)) {
        // `a.block()` is `block` called on `a`, and `a.handler()` the handler of `a`.
        val receiver = call?.extensionReceiver
        (callee as? KtSimpleNameExpression)?.let { name(it, whole.takeIf { receiver == null }) }
            ?: readAll(listOf(callee))
        receiver?.let { receiver(it, at) }
        call?.let { implicitOwner(it, at) }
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
    val key = sign + (names.keyOf(created ?: call.symbol) ?: (Code.UNNAMED + name)) +
        created?.let { names.constructorOf(call.symbol, it) }.orEmpty()
    builder.node(if (created != null) CodeKind.NEW else CodeKind.CALL, key, at, builder.typeOf(at)) {
        receivers(call, at)
        readAll(arguments)
        call.symbol.typeParameters.filter { it.isReified }.forEach { parameter ->
            builder.node(CodeKind.TYPE, Code.REIFIED, at, call.typeArgumentsMapping[parameter])
        }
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
        // Outside of an object, `import Strings.pad` makes it the receiver.
        val scope = if ((symbol as? KaClassSymbol)?.classKind == KaClassKind.COMPANION_OBJECT) {
            symbol.psi?.getStrictParentOfType<KtClassOrObject>()
        } else {
            symbol.psi
        }
        val isImported = (symbol as? KaClassSymbol)?.classKind?.isObject == true &&
            scope?.isAncestor(builder.function) != true
        builder.node(if (isImported) CodeKind.CONSTANT else CodeKind.THIS, key, at, type)
    }
}

internal fun FunctionReader.thisExpression(element: KtThisExpression): Boolean {
    val symbol = names.symbolOf(element.instanceReference) ?: return false
    instance(symbol, builder.typeOf(element), element)
    return true
}

/** An operator that a class declares for another type is also called on the class, which the source does not name. */
internal fun FunctionReader.implicitOwner(call: KaFunctionCall<*>, at: PsiElement) {
    (call.dispatchReceiver as? KaImplicitReceiverValue)?.let { receiver(it, at) }
}

/**
 * Null for a member of a class that is written in the function, as each instance has one. An `object :` is only one as
 * long as its own code uses the member; [whole] may name another.
 */
internal fun FunctionReader.localOf(symbol: KaSymbol, whole: KtQualifiedExpression? = null): Int? {
    val owner = if (symbol is KaCallableSymbol) with(session) { symbol.containingDeclaration } else null
    val isOnOther = whole != null && whole.receiverExpression !is KtThisExpression
    val isMember = owner is KaNamedClassSymbol || (owner is KaClassSymbol && isOnOther)
    return if (isMember) null else names.ownerOf(symbol)?.let { builder.localOf(it) }
}

package io.pfaulabs.kotachi.semantic

import com.intellij.psi.PsiElement
import org.jetbrains.kotlin.analysis.api.resolution.successfulVariableAccessCall
import org.jetbrains.kotlin.analysis.api.symbols.KaClassLikeSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaClassSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaEnumEntrySymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaTypeParameterSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaVariableSymbol
import org.jetbrains.kotlin.analysis.api.types.KaType
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtClassBody
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtDestructuringDeclaration
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtPropertyAccessor
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtSimpleNameExpression

internal fun FunctionReader.accessor(accessor: KtPropertyAccessor) =
    builder.node(CodeKind.LAMBDA, if (accessor.isGetter) "get" else "set", accessor) {
        accessor.valueParameters.forEach { bind(it) }
        readAll(listOf(accessor.bodyExpression))
    }

internal fun FunctionReader.lambda(element: KtLambdaExpression) {
    val literal = element.functionLiteral
    builder.node(CodeKind.LAMBDA, with(session) { useOf(element) }, literal, builder.typeOf(element)) {
        val symbol = with(session) { literal.symbol }
        symbol.receiverParameter?.let { bindReceiver(literal, literal.lBrace, it.returnType) }
        literal.valueParameters.forEach { bind(it) }
        if (!literal.hasParameterSpecification()) {
            symbol.valueParameters.singleOrNull()?.let {
                val local = CodeLocal(builder.declare(literal, "it"), it.returnType)
                builder.local(CodeKind.BIND, "", literal.lBrace, local)
            }
        }

        literal.bodyExpression?.let { body ->
            builder.node(CodeKind.BLOCK, "", body) { readAll(body.statements) }
        }
    }
}

internal fun FunctionReader.declaration(element: PsiElement): Boolean {
    when (element) {
        is KtProperty -> builder.node(CodeKind.LET, propertyLabel(element), element) {
            element.receiverTypeReference?.let { bindReceiver(element, it, with(session) { it.type }) }
            readAll(listOf(element.delegateExpression ?: element.initializer))
            bind(element)
            element.accessors.forEach { accessor(it) }
        }

        is KtDestructuringDeclaration ->
            builder.node(CodeKind.LET, if (element.isVar) "var ()" else "val ()", element) {
                readAll(listOf(element.initializer))
                element.entries.forEach { bind(it, names.targetOf(it) ?: "_") }
            }

        is KtNamedFunction -> localFunction(element)

        else -> return false
    }
    return true
}

/** Delegates that give one value whatever the name of the property is; a `Map` looks the name up. */
private val NAMELESS_DELEGATES = setOf(
    "${EXT_PREFIX}kotlin.getValue",
    "${EXT_PREFIX}androidx.compose.runtime.getValue",
    "${EXT_PREFIX}androidx.compose.runtime.setValue",
)

private fun FunctionReader.propertyLabel(property: KtProperty): String {
    val delegate = property.delegate?.let { names.targetOf(it) ?: Code.UNNAMED }
    val usesName = NAMELESS_DELEGATES.fold(delegate.orEmpty()) { keys, known -> keys.replace(known, "") }.contains('|')
    return listOfNotNull(
        "lateinit".takeIf { property.hasModifier(KtTokens.LATEINIT_KEYWORD) },
        if (property.isVar) "var" else "val",
        delegate?.let { "by $it" },
        property.name.takeIf { usesName },
        memberName(property).ifEmpty { null },
    ).joinToString(" ")
}

/** Other code uses a member of an object or a class by its name, which may override another. */
private fun memberName(member: KtNamedDeclaration): String {
    val isMember = member.parent is KtClassBody || (member as? KtParameter)?.hasValOrVar() == true
    val isSeen = isMember && !member.hasModifier(KtTokens.PRIVATE_KEYWORD)
    return if (isSeen) "${member.modifierList?.text.orEmpty()} ${member.name.orEmpty()}".trim() else ""
}

private fun FunctionReader.localFunction(element: KtNamedFunction) {
    val local = CodeLocal(builder.declare(element, element.name ?: "fun"), with(session) { element.symbol.returnType })
    builder.local(
        CodeKind.LAMBDA,
        listOf("fun", memberName(element).ifEmpty { element.modifierList?.text.orEmpty() }).joinToString(" "),
        element,
        local,
    ) {
        element.receiverTypeReference?.let { bindReceiver(element, it, with(session) { it.type }) }
        element.valueParameters.forEach { bind(it) }
        readAll(listOf(element.bodyExpression))
    }
}

internal fun FunctionReader.bind(declaration: KtDeclaration, label: String = "") {
    val type = with(session) { (declaration.symbol as? KaVariableSymbol)?.returnType }
    val local = CodeLocal(builder.declare(declaration, declaration.name ?: "_"), type)
    val parameter = declaration as? KtParameter
    // Which exceptions a `catch` takes is no matter of a type parameter.
    val caught = type?.takeIf { parameter?.isCatchParameter == true }?.let { "catch " + builder.shown(it) }
    val member = parameter?.let { memberName(it) }.orEmpty()
    builder.local(CodeKind.BIND, caught ?: label.ifEmpty { member }, declaration, local) {
        parameter?.defaultValue?.let { read(it) }
        parameter?.destructuringDeclaration?.entries?.forEach { bind(it, names.targetOf(it) ?: "_") }
    }
}

internal fun FunctionReader.bindReceiver(owner: PsiElement, at: PsiElement, type: KaType) =
    builder.local(CodeKind.BIND, "receiver", at, CodeLocal(builder.declare(owner, "this", isReceiver = true), type))

/** `x`, or `a.x` as [whole]. */
internal fun FunctionReader.name(element: KtSimpleNameExpression, whole: KtQualifiedExpression?) {
    val at = whole ?: element
    val symbol = names.symbolOf(element)
    val local = symbol?.let { localOf(it, whole) }
    val key = symbol?.let { names.keyOf(it) } ?: (Code.UNNAMED + element.text)
    when {
        local != null -> builder.local(CodeKind.LOCAL, "", at, CodeLocal(local, builder.typeOf(at)))

        symbol is KaTypeParameterSymbol ->
            builder.node(CodeKind.TYPE, builder.normalized(symbol.name.asString()), at)

        symbol is KaEnumEntrySymbol -> node(CodeKind.CONSTANT, key, at)

        symbol is KaVariableSymbol -> variable(symbol, safe(whole) + key, element, at)

        key.startsWith(Code.UNNAMED) -> node(CodeKind.OTHER, key, at, listOf(whole?.receiverExpression))

        symbol is KaClassLikeSymbol -> className(symbol, key, at)

        else -> builder.node(CodeKind.OTHER, "reference $key", at) {
            // `::scale` of the class of the function is bound to its instance.
            names.ownerOfReference(element, symbol)?.let { builder.node(CodeKind.THIS, it, at) }
        }
    }
}

private fun FunctionReader.variable(symbol: KaVariableSymbol, label: String, element: KtExpression, at: KtExpression) {
    val [access, isNarrowed] = with(session) {
        element.resolveToCall()?.successfulVariableAccessCall() to (at.smartCastInfo != null)
    }
    val kind = names.kindOf(symbol)
    // After a check the property has another type than before it.
    builder.node(if (isNarrowed && kind == CodeKind.GET) CodeKind.READ else kind, label, at, builder.typeOf(at)) {
        if (kind == CodeKind.CONSTANT) {
            // `Flag.CODE` is `CODE`, and `flag?.CODE` is not.
            readAll(listOf((at as? KtQualifiedExpression)?.receiverExpression?.takeIf { !names.isClass(it) }))
        } else {
            access?.let { receivers(it, at) }
        }
    }
}

private fun FunctionReader.className(symbol: KaClassLikeSymbol, key: String, at: KtExpression) {
    val isObject = (symbol as? KaClassSymbol)?.classKind?.isObject == true
    val label = if (isObject) key else symbol.classId?.asFqNameString() ?: key
    node(if (isObject) CodeKind.CONSTANT else CodeKind.TYPE, label, at)
}

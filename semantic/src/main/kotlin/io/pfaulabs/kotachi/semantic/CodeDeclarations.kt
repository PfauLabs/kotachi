package io.pfaulabs.kotachi.semantic

import com.intellij.psi.PsiElement
import org.jetbrains.kotlin.analysis.api.resolution.symbol
import org.jetbrains.kotlin.analysis.api.symbols.KaVariableSymbol
import org.jetbrains.kotlin.analysis.api.types.KaType
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtClassBody
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtDestructuringDeclaration
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtProperty

internal fun FunctionReader.lambda(element: KtLambdaExpression) {
    val literal = element.functionLiteral
    builder.node(CodeKind.LAMBDA, "", literal, builder.typeOf(element)) {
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
        is KtProperty -> builder.node(CodeKind.LET, keywords(element), element) {
            readAll(listOf(element.delegateExpression ?: element.initializer))
            bind(element)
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

internal fun keywords(property: KtProperty): String = listOfNotNull(
    "lateinit".takeIf { property.hasModifier(KtTokens.LATEINIT_KEYWORD) },
    if (property.isVar) "var" else "val",
    "by".takeIf { property.hasDelegate() },
).joinToString(" ")

/** Code calls a function of an object by its name. */
private fun memberName(function: KtNamedFunction): String =
    if (function.parent is KtClassBody) function.name.orEmpty() else ""

private fun FunctionReader.localFunction(element: KtNamedFunction) {
    val local = CodeLocal(builder.declare(element, element.name ?: "fun"), with(session) { element.symbol.returnType })
    builder.local(
        CodeKind.LAMBDA,
        listOf("fun", element.modifierList?.text.orEmpty(), memberName(element)).joinToString(" "),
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
    builder.local(CodeKind.BIND, label, declaration, local) {
        parameter?.defaultValue?.let { read(it) }
        parameter?.destructuringDeclaration?.entries?.forEach { bind(it, names.targetOf(it) ?: "_") }
    }
}

internal fun FunctionReader.bindReceiver(owner: PsiElement, at: PsiElement, type: KaType) =
    builder.local(CodeKind.BIND, "receiver", at, CodeLocal(builder.declare(owner, "this", isReceiver = true), type))

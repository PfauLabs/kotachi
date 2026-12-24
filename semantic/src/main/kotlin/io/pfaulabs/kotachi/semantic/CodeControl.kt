package io.pfaulabs.kotachi.semantic

import com.intellij.psi.PsiElement
import org.jetbrains.kotlin.analysis.api.resolution.successfulFunctionCallOrNull
import org.jetbrains.kotlin.idea.references.mainReference
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtAnnotatedExpression
import org.jetbrains.kotlin.psi.KtArrayAccessExpression
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtBinaryExpressionWithTypeRHS
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtBreakExpression
import org.jetbrains.kotlin.psi.KtConstantExpression
import org.jetbrains.kotlin.psi.KtContinueExpression
import org.jetbrains.kotlin.psi.KtDeclarationWithBody
import org.jetbrains.kotlin.psi.KtDoWhileExpression
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtExpressionWithLabel
import org.jetbrains.kotlin.psi.KtForExpression
import org.jetbrains.kotlin.psi.KtFunctionLiteral
import org.jetbrains.kotlin.psi.KtIfExpression
import org.jetbrains.kotlin.psi.KtIsExpression
import org.jetbrains.kotlin.psi.KtLabeledExpression
import org.jetbrains.kotlin.psi.KtLoopExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtPrefixExpression
import org.jetbrains.kotlin.psi.KtReturnExpression
import org.jetbrains.kotlin.psi.KtThrowExpression
import org.jetbrains.kotlin.psi.KtUnaryExpression
import org.jetbrains.kotlin.psi.KtWhenConditionInRange
import org.jetbrains.kotlin.psi.KtWhenConditionIsPattern
import org.jetbrains.kotlin.psi.KtWhenEntry
import org.jetbrains.kotlin.psi.KtWhenExpression
import org.jetbrains.kotlin.psi.KtWhileExpressionBase

internal fun FunctionReader.control(element: PsiElement): Boolean {
    when (element) {
        is KtBlockExpression -> builder.node(CodeKind.BLOCK, "", element) { readAll(element.statements) }

        is KtIfExpression ->
            node(CodeKind.IF, "", element, listOf(element.condition, element.then, element.`else`))

        is KtReturnExpression -> {
            val depth = depthOf(element)
            val kind = if (depth == null) CodeKind.RETURN else CodeKind.YIELD
            builder.node(kind, "${depth ?: ""}", element) { readAll(listOf(element.returnedExpression)) }
        }

        is KtBreakExpression, is KtContinueExpression ->
            builder.node(CodeKind.BREAK, "${depthOf(element)} ${element.node.firstChildNode.text}", element)

        is KtThrowExpression ->
            builder.node(CodeKind.THROW, "", element) { readAll(listOf(element.thrownExpression)) }

        else -> return loop(element) || choice(element)
    }
    return true
}

/** A `when` and its parts. */
private fun FunctionReader.choice(element: PsiElement): Boolean {
    when (element) {
        is KtWhenExpression -> {
            val subject = element.subjectVariable ?: element.subjectExpression
            node(CodeKind.WHEN, if (subject == null) "" else "subject", element, listOf(subject) + element.entries)
        }

        is KtWhenEntry ->
            node(
                CodeKind.ENTRY,
                "${element.conditions.size}",
                element,
                buildList {
                    addAll(element.conditions)
                    add(element.guard)
                    add(element.expression)
                },
            )

        is KtWhenConditionIsPattern ->
            node(CodeKind.PATTERN, if (element.isNegated) "!is" else "is", element, listOf(element.typeReference))

        is KtWhenConditionInRange -> {
            val sign = element.operationReference
            val label = listOfNotNull(sign.text, names.targetOf(sign)).joinToString(" ")
            node(CodeKind.PATTERN, label, element, listOf(element.rangeExpression))
        }

        else -> return false
    }
    return true
}

private fun FunctionReader.loop(element: PsiElement): Boolean {
    when (element) {
        is KtForExpression -> builder.node(CodeKind.LOOP, "for ${names.targetOf(element).orEmpty()}", element) {
            readAll(listOf(element.loopRange))
            element.loopParameter?.let { bind(it) }
            readAll(listOf(element.body))
        }

        is KtWhileExpressionBase -> builder.node(CodeKind.LOOP, element.node.elementType.toString(), element) {
            // The condition of `do` uses what the body declares.
            val parts = listOf(element.condition, element.body)
            readAll(if (element is KtDoWhileExpression) parts.reversed() else parts)
        }

        else -> return false
    }
    return true
}

/** How many lambdas a `return` leaves before the one it ends; null when it leaves the function. */
private fun FunctionReader.depthOf(jump: KtReturnExpression): Int? {
    val target = with(session) { jump.getTargetLabel()?.mainReference?.resolveToSymbol()?.psi }
    val around = functionsAround(jump, builder.function)
    return around.indexOfFirst { it == target || (target == null && it !is KtFunctionLiteral) }.takeIf { it >= 0 }
}

private fun functionsAround(element: PsiElement, function: KtNamedFunction): List<PsiElement> =
    generateSequence(element.parent) { it.parent }.takeWhile { it != function }
        .filter { it is KtDeclarationWithBody }.toList()

/** How many loops a `break` or `continue` leaves before its own. */
private fun depthOf(jump: KtExpressionWithLabel): Int {
    val label = jump.getLabelName()
    return generateSequence(jump.parent) { it.parent }.filterIsInstance<KtLoopExpression>()
        .indexOfFirst { loop ->
            val marks = generateSequence(loop.parent) { it.parent }
                .takeWhile { it is KtLabeledExpression || it is KtAnnotatedExpression }
            label == null || marks.any { (it as? KtLabeledExpression)?.getLabelName() == label }
        }
}

private val LAZY_OPERATORS = setOf(KtTokens.ANDAND, KtTokens.OROR, KtTokens.ELVIS)

internal fun FunctionReader.operation(element: PsiElement): Boolean {
    when (element) {
        is KtArrayAccessExpression ->
            operator("[]", element, listOf(element.arrayExpression) + element.indexExpressions, element)

        is KtBinaryExpression -> binary(element)

        is KtUnaryExpression -> unary(element)

        is KtIsExpression ->
            node(
                CodeKind.OPERATOR,
                element.operationReference.text,
                element,
                listOf(element.leftHandSide, element.typeReference),
            )

        is KtBinaryExpressionWithTypeRHS ->
            node(CodeKind.OPERATOR, element.operationReference.text, element, listOf(element.left, element.right))

        else -> return false
    }
    return true
}

private fun FunctionReader.operator(
    text: String,
    element: KtExpression,
    operands: List<KtExpression?>,
    reference: KtElement,
    kind: CodeKind = CodeKind.OPERATOR,
) {
    val target = names.targetOf(reference)
    val label = listOfNotNull(text.ifEmpty { null }, target).joinToString(" ")
    val type = if (kind == CodeKind.ASSIGN) null else builder.typeOf(element)
    builder.node(kind, label, element, type) {
        readAll(operands)
        // Only an extension can have a receiver besides its operands.
        if (target != null && '[' in target) {
            with(session) { element.resolveToCall()?.successfulFunctionCallOrNull() }?.let {
                implicitOwner(it, element)
            }
        }
    }
}

private fun FunctionReader.binary(element: KtBinaryExpression) {
    val sign = element.operationReference
    val operands = listOf(element.left, element.right)
    when (element.operationToken) {
        in LAZY_OPERATORS -> node(CodeKind.LAZY, sign.text, element, operands)

        in KtTokens.ALL_ASSIGNMENTS -> {
            operator(sign.text, element, operands, sign, CodeKind.ASSIGN)
        }

        KtTokens.IDENTIFIER -> operator("", element, operands, sign, CodeKind.CALL)

        else -> operator(sign.text, element, operands, sign)
    }
}

private fun FunctionReader.unary(element: KtUnaryExpression) {
    val operand = element.baseExpression
    val sign = element.operationReference
    val isPrefix = element is KtPrefixExpression
    val text = (if (isPrefix) "pre" else "post") + sign.text
    when {
        isPrefix && operand is KtConstantExpression -> node(CodeKind.LITERAL, element.text, element)

        element.operationToken == KtTokens.PLUSPLUS || element.operationToken == KtTokens.MINUSMINUS ->
            operator(text, element, listOf(operand), sign, CodeKind.ASSIGN)

        else -> operator(text, element, listOf(operand), sign)
    }
}

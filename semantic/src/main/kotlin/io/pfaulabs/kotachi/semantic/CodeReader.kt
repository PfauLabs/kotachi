package io.pfaulabs.kotachi.semantic

import com.intellij.psi.PsiComment
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiWhiteSpace
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.lexer.KtModifierKeywordToken
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtAnnotatedExpression
import org.jetbrains.kotlin.psi.KtAnonymousInitializer
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtConstantExpression
import org.jetbrains.kotlin.psi.KtContainerNode
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtLabeledExpression
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtParenthesizedExpression
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtSimpleNameExpression
import org.jetbrains.kotlin.psi.KtStringTemplateExpression
import org.jetbrains.kotlin.psi.KtSuperExpression
import org.jetbrains.kotlin.psi.KtThisExpression
import org.jetbrains.kotlin.psi.KtTypeReference
import org.jetbrains.kotlin.psi.KtValueArgument
import org.jetbrains.kotlin.psi.KtValueArgumentName
import org.jetbrains.kotlin.psi.KtWhenConditionWithExpression

/** Shorter functions hold nothing worth sharing. */
private const val MIN_TEXT = 60

private val FUNCTION_MODIFIERS = listOf(KtTokens.SUSPEND_KEYWORD, KtTokens.INLINE_KEYWORD, KtTokens.TAILREC_KEYWORD)
private val PARAMETER_MODIFIERS =
    listOf(KtTokens.VARARG_KEYWORD, KtTokens.CROSSINLINE_KEYWORD, KtTokens.NOINLINE_KEYWORD)

/** They stand for what the kind and the children of a node say already. */
private val PUNCTUATION = setOf(
    KtTokens.LPAR,
    KtTokens.RPAR,
    KtTokens.LBRACE,
    KtTokens.RBRACE,
    KtTokens.COMMA,
    KtTokens.SEMICOLON,
)

/** Reads the [Code] of functions, properties and the `init` of classes. */
internal class CodeReader(private val symbolResolver: SymbolResolver, private val sourceIndex: SourceIndex) {
    fun read(session: KaSession, declaration: KtDeclaration, key: String): Code? {
        val [owner, body] = codeIn(declaration) ?: return null
        if (body < MIN_TEXT) {
            return null
        }

        val builder = CodeBuilder(session, owner)
        val reader = FunctionReader(session, builder, CodeNames(session, symbolResolver, key))
        when (owner) {
            is KtNamedFunction -> reader.read(owner)
            is KtProperty -> reader.property(owner)
            is KtAnonymousInitializer -> reader.initializer(owner)
        }
        return builder.build(sourceIndex.pos(owner))
    }

    /** What has the code of [declaration], and how long the code is. Of several `init`s it is the longest. */
    private fun codeIn(declaration: KtDeclaration): Pair<KtDeclaration, Int>? = when (declaration) {
        is KtNamedFunction -> declaration to (declaration.bodyExpression?.textLength ?: 0)

        is KtProperty ->
            declaration to
                listOf(declaration.initializer, declaration.delegateExpression, declaration.getter, declaration.setter)
                    .sumOf { it?.textLength ?: 0 }

        is KtClassOrObject -> declaration.getAnonymousInitializers().maxByOrNull { it.textLength }
            ?.let { it to it.textLength }

        else -> null
    }
}

/** Adds the nodes for the code of a function to [builder]. The functions below do it for each kind of code. */
internal class FunctionReader(val session: KaSession, val builder: CodeBuilder, val names: CodeNames) {
    fun read(function: KtNamedFunction) {
        val resultType = with(session) { function.symbol.returnType }
        val isComposable = function.annotationEntries.any { it.shortName?.asString() == "Composable" }
        val label = buildList {
            if (isComposable) {
                add("composable")
            }

            addAll(modifiers(function, FUNCTION_MODIFIERS))
            addAll(bounds(function))
        }
        builder.node(CodeKind.FUNCTION, label.joinToString(" "), function, resultType) {
            function.receiverTypeReference?.let { bindReceiver(function, it, with(session) { it.type }) }
            function.valueParameters.forEach { bind(it, modifiers(it, PARAMETER_MODIFIERS).joinToString(" ")) }
            body(function.bodyExpression, isUnit = with(session) { resultType.isUnitType })
        }
    }

    private fun modifiers(declaration: KtDeclaration, known: List<KtModifierKeywordToken>): List<String> =
        known.filter { declaration.hasModifier(it) }.map { it.value }

    /** What each type parameter has to be, `<>` when it can be any type. */
    private fun bounds(function: KtNamedFunction): List<String> = with(session) {
        function.symbol.typeParameters.map { parameter ->
            val reified = "reified ".takeIf { parameter.isReified }.orEmpty()
            "<$reified${builder.normalized(boundsOf(parameter))}>"
        }
    }

    fun body(body: KtExpression?, isUnit: Boolean) {
        when {
            body == null -> Unit

            body is KtBlockExpression -> body.statements.forEach { read(it) }

            isUnit -> read(body)

            // `= x` is `{ return x }`.
            else -> builder.node(CodeKind.RETURN, "", body) { read(body) }
        }
    }

    fun read(element: PsiElement) {
        val isRead = wrapper(element) || value(element) || operation(element) || declaration(element) ||
            control(element)
        if (!isRead) {
            other(element)
        }
    }

    fun readAll(elements: List<PsiElement?>) = elements.forEach { element -> element?.let { read(it) } }

    fun node(kind: CodeKind, label: String, element: PsiElement, children: List<PsiElement?> = emptyList()) =
        builder.node(kind, label, element, builder.typeOf(element)) { readAll(children) }
}

/** A property is a function without parameters: a lone getter is its body, or else it returns its first value. */
private fun FunctionReader.property(property: KtProperty) {
    val type = with(session) { property.symbol.returnType }
    val value = property.delegateExpression ?: property.initializer
    builder.node(CodeKind.FUNCTION, "", property, type) {
        property.receiverTypeReference?.let { bindReceiver(property, it, with(session) { it.type }) }
        value?.let { body(it, isUnit = property.delegate != null) }
        if (value == null && property.setter == null) {
            body(property.getter?.bodyExpression, isUnit = false)
        } else {
            property.accessors.forEach { accessor(it) }
        }
    }
}

private fun FunctionReader.initializer(initializer: KtAnonymousInitializer) =
    builder.node(CodeKind.FUNCTION, "", initializer, with(session) { builtinTypes.unit }) {
        body(initializer.body, isUnit = true)
    }

/** Code that means what it holds. Each of these functions tells whether the element was one of its kind. */
private fun FunctionReader.wrapper(element: PsiElement): Boolean {
    val inner = when (element) {
        is KtParenthesizedExpression -> element.expression
        is KtLabeledExpression -> element.baseExpression
        is KtAnnotatedExpression -> element.baseExpression
        is KtWhenConditionWithExpression -> element.expression
        is KtBlockExpression -> element.statements.singleOrNull()?.takeIf { it !is KtDeclaration }
        is KtValueArgument -> element.takeIf { !it.isNamed() && !it.isSpread }?.getArgumentExpression()
        is KtContainerNode -> element.children.singleOrNull()
        else -> null
    }
    inner?.let { read(it) }
    return inner != null
}

internal fun FunctionReader.value(element: PsiElement): Boolean {
    when (element) {
        is KtConstantExpression -> node(CodeKind.LITERAL, element.text, element)
        is KtStringTemplateExpression -> template(element)
        is KtTypeReference -> builder.node(CodeKind.TYPE, builder.shown(with(session) { element.type }), element)
        is KtQualifiedExpression -> return qualified(element)
        is KtCallExpression -> call(element, null)
        is KtSimpleNameExpression -> name(element, null)
        is KtThisExpression -> return thisExpression(element)
        is KtSuperExpression -> node(CodeKind.SUPER, element.text, element)
        is KtLambdaExpression -> lambda(element)
        else -> return false
    }
    return true
}

private fun FunctionReader.template(element: KtStringTemplateExpression) {
    if (!element.hasInterpolation()) {
        node(CodeKind.LITERAL, element.text, element)
        return
    }

    val quote = element.firstChild.text
    val type = builder.typeOf(element)
    builder.node(CodeKind.TEMPLATE, quote, element, type) {
        for (entry in element.entries) {
            entry.expression?.let { read(it) } ?: builder.node(CodeKind.LITERAL, quote + entry.text, entry, type)
        }
    }
}

/** Any other code: its keywords and names, and what it calls. */
private fun FunctionReader.other(element: PsiElement) {
    val words = generateSequence(element.firstChild) { it.nextSibling }
        .filter { it.firstChild == null && it !is PsiWhiteSpace && it !is PsiComment }
        .filter { it.node.elementType !in PUNCTUATION }
        .map { it.text }
    val argument = (element as? KtValueArgument)?.getArgumentName()?.asName?.asString()
    val kind = if (element is KtValueArgument) CodeKind.ARGUMENT else CodeKind.OTHER
    val label = listOfNotNull(element.node.elementType.toString(), names.targetOf(element), argument) + words
    builder.node(kind, label.joinToString(" "), element, builder.typeOf(element)) {
        for (child in element.children) {
            when (child) {
                is KtParameter -> bind(child)
                is PsiComment, is PsiWhiteSpace, is KtValueArgumentName -> {}
                else -> read(child)
            }
        }
    }
}

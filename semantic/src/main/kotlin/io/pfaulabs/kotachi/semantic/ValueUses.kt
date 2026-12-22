package io.pfaulabs.kotachi.semantic

import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.resolution.KaExplicitReceiverValue
import org.jetbrains.kotlin.analysis.api.resolution.KaFunctionCall
import org.jetbrains.kotlin.analysis.api.resolution.successfulFunctionCallOrNull
import org.jetbrains.kotlin.analysis.api.resolution.symbol
import org.jetbrains.kotlin.analysis.api.types.KaClassType
import org.jetbrains.kotlin.analysis.api.types.KaFunctionType
import org.jetbrains.kotlin.analysis.api.types.KaType
import org.jetbrains.kotlin.analysis.api.types.KaTypeParameterType
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtConstantExpression
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtIfExpression
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtPsiUtil
import org.jetbrains.kotlin.psi.KtReturnExpression
import org.jetbrains.kotlin.psi.KtStringTemplateExpression
import org.jetbrains.kotlin.psi.KtWhenExpression
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType
import java.util.TreeMap

private val ANY_NAMES = setOf("kotlin.Any", "java.lang.Object")
private val CLASS_NAMES = setOf("kotlin.reflect.KClass", "java.lang.Class")

/** Calls on a collection that compare its elements. */
private val COMPARING_CALLS = setOf(
    "contains",
    "containsAll",
    "distinct",
    "distinctUntilChanged",
    "indexOf",
    "intersect",
    "lastIndexOf",
    "minus",
    "remove",
    "removeAll",
    "subtract",
    "union",
)

/** Calls that pass on what their lambda returns only when it differs from the last value. */
private val CONFLATING_CALLS = setOf("androidx.compose.runtime.derivedStateOf", "androidx.compose.runtime.snapshotFlow")

/** Collections that hash or compare what their first type argument holds. */
private val HASHING_TYPES = Regex("""(java\.util\.|kotlin\.collections\.)(\w+\.)?\w*(Set|Map)""")

/** Collects [ValueUse]s, the first position of each. */
internal class ValueUses(private val sourceIndex: SourceIndex) {
    private data class Key(val unit: String, val type: String, val kind: ValueUseKind) : Comparable<Key> {
        override fun compareTo(other: Key): Int = compareValuesBy(this, other, Key::unit, Key::type, Key::kind)
    }

    private val found = TreeMap<Key, Pos>()

    fun ofUnit(unitId: String): List<ValueUse> =
        found.entries.filter { it.key.unit == unitId }.map { [key, pos] -> ValueUse(key.type, key.kind, key.unit, pos) }

    /** Records how [element] uses the values in it: calls, comparisons, templates and values that become `Any`. */
    fun visit(session: KaSession, element: KtElement, resolver: SymbolResolver, unitId: String) {
        val reader = ValueUseReader(resolver) { type, kind, at ->
            found.merge(Key(unitId, type, kind), sourceIndex.pos(at)) { a, b -> minOf(a, b) }
        }
        with(reader) {
            when (element) {
                is KtCallExpression -> session.call(element)
                is KtBinaryExpression -> session.comparison(element)
                is KtStringTemplateExpression -> session.template(element)
                is KtNamedFunction -> session.result(element)
                is KtProperty -> session.initialValue(element)
                is KtReturnExpression -> session.returned(element)
            }
        }
    }
}

private class ValueUseReader(
    private val resolver: SymbolResolver,
    private val report: (type: String, kind: ValueUseKind, at: KtExpression) -> Unit,
) {
    fun KaSession.template(template: KtStringTemplateExpression) {
        template.entries.mapNotNull { it.expression }.forEach { record(it.expressionType, ValueUseKind.OPAQUE, it) }
    }

    fun KaSession.comparison(binary: KtBinaryExpression) {
        val sides = listOfNotNull(binary.left, binary.right)
        val compared = when (binary.operationToken) {
            // `x == null` compares no property.
            KtTokens.EQEQ, KtTokens.EXCLEQ -> if (sides.any { it is KtConstantExpression }) emptyList() else sides

            KtTokens.IN_KEYWORD, KtTokens.NOT_IN -> sides.take(1)

            else -> emptyList()
        }
        compared.forEach { record(it.expressionType, ValueUseKind.EQUALITY, it) }
    }

    fun KaSession.call(call: KtCallExpression) {
        val resolved = call.resolveToCall()?.successfulFunctionCallOrNull() ?: return
        for ([argument, signature] in resolved.valueArgumentMapping) {
            val type = signature.symbol.returnType
            if (takesAnything(type)) {
                handedOver(argument)
            } else if (returnsAnything(type)) {
                handedOver((argument as? KtLambdaExpression)?.bodyExpression)
                record((argument.expressionType as? KaFunctionType)?.returnType, ValueUseKind.OPAQUE, argument)
            }
        }

        if (resolved.symbol.callableId?.asSingleFqName()?.asString() in CONFLATING_CALLS) {
            record(call.expressionType, ValueUseKind.EQUALITY, call)
        }

        receiverUse(resolved, call)
        record(hashedType(call.expressionType), ValueUseKind.EQUALITY, call)
    }

    /** `fun payload(): Any = order`: whoever gets the result no longer knows its class, but may serialize it. */
    fun KaSession.result(function: KtNamedFunction) {
        if (function.hasDeclaredReturnType() && isAny(function.symbol.returnType)) {
            handedOver(function.bodyExpression.takeUnless { function.hasBlockBody() })
        }
    }

    fun KaSession.initialValue(property: KtProperty) {
        if (property.typeReference != null && isAny(property.returnType)) {
            handedOver(property.initializer)
        }
    }

    fun KaSession.returned(expression: KtReturnExpression) {
        val from = expression.getStrictParentOfType<KtNamedFunction>() ?: return
        if (expression.getTargetLabel() == null && from.hasDeclaredReturnType() && isAny(from.symbol.returnType)) {
            handedOver(expression.returnedExpression)
        }
    }

    /** [expression] becomes an `Any`; the type of a branching one says less than those of its branches. */
    private fun KaSession.handedOver(expression: KtExpression?) {
        when (val value = expression?.let { KtPsiUtil.safeDeparenthesize(it) }) {
            null -> Unit
            is KtBlockExpression -> handedOver(value.statements.lastOrNull())
            is KtIfExpression -> listOf(value.then, value.`else`).forEach { handedOver(it) }
            is KtWhenExpression -> value.entries.forEach { handedOver(it.expression) }
            else -> record(value.expressionType, ValueUseKind.OPAQUE, value)
        }
    }

    /** `x.toString()`, `x.hashCode()`, `x.equals(y)`, and `list.distinct()`. */
    private fun KaSession.receiverUse(resolved: KaFunctionCall<*>, call: KtCallExpression) {
        val kind = when (resolved.symbol.callableId?.callableName?.asString()) {
            null -> return
            "toString" -> ValueUseKind.OPAQUE
            "hashCode", "equals", in COMPARING_CALLS -> ValueUseKind.EQUALITY
            else -> return
        }
        val receiver = resolved.dispatchReceiver ?: resolved.extensionReceiver
        record((receiver as? KaExplicitReceiverValue)?.type, kind, call)
    }

    /** Reports every project class in [type]: `List<Order>` handed to a serializer hands it the orders. */
    private fun KaSession.record(type: KaType?, kind: ValueUseKind, at: KtExpression) {
        val bare = type?.fullyExpandedType?.lowerBoundIfFlexible()
        if (bare is KaTypeParameterType) {
            // `event: E` in a base class: any subtype of its bound. A bound may name `E` again, so not its arguments.
            bare.symbol.upperBounds.forEach { bound -> recordClass(bound.fullyExpandedType, kind, at) }
            return
        }

        recordClass(bare, kind, at)
        // `it::class` hands over the class of the value, not the value.
        if (bare is KaClassType && bare.classId.asFqNameString() !in CLASS_NAMES) {
            bare.typeArguments.forEach { record(it.type, kind, at) }
        }
    }

    private fun KaSession.recordClass(type: KaType?, kind: ValueUseKind, at: KtExpression) {
        val classType = type?.lowerBoundIfFlexible() as? KaClassType ?: return
        val key = resolver.targetOf(this, classType.symbol)?.key
        if (key != null && !key.startsWith(EXT_PREFIX)) {
            report(key, kind, at)
        }
    }
}

private fun KaSession.returnsAnything(type: KaType): Boolean =
    (type.fullyExpandedType.lowerBoundIfFlexible() as? KaFunctionType)?.let { isAny(it.returnType) } == true

/** The type that a `Set<T>` or `Map<T, V>` hashes or compares. */
private fun KaSession.hashedType(type: KaType?): KaType? {
    val collection = type?.fullyExpandedType?.lowerBoundIfFlexible() as? KaClassType ?: return null
    val hashes = HASHING_TYPES.matches(collection.classId.asFqNameString())
    return if (hashes) collection.typeArguments.firstOrNull()?.type else null
}

/** `Any`, or a reified `T`, whose class a serializer looks into. */
private fun KaSession.takesAnything(type: KaType): Boolean {
    val bare = type.fullyExpandedType.lowerBoundIfFlexible()
    if (bare is KaTypeParameterType) {
        return bare.symbol.isReified
    }

    return isAny(bare)
}

private fun KaSession.isAny(type: KaType): Boolean =
    (type.fullyExpandedType.lowerBoundIfFlexible() as? KaClassType)?.classId?.asFqNameString() in ANY_NAMES

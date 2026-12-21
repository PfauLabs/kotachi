package io.pfaulabs.kotachi.semantic

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.resolution.successfulFunctionCallOrNull
import org.jetbrains.kotlin.analysis.api.symbols.KaVariableSymbol
import org.jetbrains.kotlin.analysis.api.types.KaClassType
import org.jetbrains.kotlin.analysis.api.types.KaType
import org.jetbrains.kotlin.idea.references.mainReference
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtCallElement
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtFunctionLiteral
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtStringTemplateExpression
import org.jetbrains.kotlin.psi.KtTypeArgumentList
import org.jetbrains.kotlin.psi.KtValueArgument
import org.jetbrains.kotlin.psi.KtValueArgumentList
import java.util.IdentityHashMap

private const val MAX_LOCAL_VAL_HOPS = 2

private val TIME_OR_NUMBER_EXACT = setOf(
    "kotlin.Int",
    "kotlin.Long",
    "kotlin.Double",
    "kotlin.Float",
    "kotlin.Short",
    "kotlin.Byte",
    "java.util.Date",
    "java.util.Calendar",
)

private val TIME_OR_NUMBER_PREFIXES = listOf(
    "java.time.",
    "kotlin.time.",
    "kotlinx.datetime.",
    "org.joda.time.",
)

private val DURATION_CALL_NAMES = setOf(
    "measureTime",
    "measureTimeMillis",
    "measureNanoTime",
    "measureTimedValue",
    "elapsedNow",
    "between",
)

private enum class FlowStep { PROPAGATE, DURATION_PROPAGATE, STOP }

internal data class ArgFlow(val argOf: String?, val flowsInto: List<String>)

/** The calls a reference's value flows into: [Ref.argOf] and [Ref.flowsInto]. */
internal class ArgumentFlow(private val symbolResolver: SymbolResolver) {
    private val argumentCallCache = IdentityHashMap<KtElement, String>() // determinism: lookup only

    /** [Ref.argOf] and [Ref.flowsInto] of a reference of [kind] at [element]. */
    fun flowOf(session: KaSession, element: KtElement, kind: RefKind, external: Boolean, isTest: Boolean): ArgFlow =
        with(session) {
            val testExternalCall = external && kind == RefKind.CALL && isTest
            val argOf = if (!external || testExternalCall) argumentOf(element, kind, testExternalCall) else null
            val flowsInto = if (testExternalCall) flowsInto(element) else emptyList()
            ArgFlow(argOf, flowsInto)
        }

    /**
     * The function whose argument contains [element], within the same declaration: the call
     * the value flows into directly, as in `assertTrue(System.nanoTime() - start < 100)` or
     * `elapsed shouldBeLessThan 100`.
     */
    private fun KaSession.argumentOf(element: KtElement, kind: RefKind, stopAtStringTemplate: Boolean): String? {
        if (kind == RefKind.IMPORT) {
            return null
        }

        var child: PsiElement = element
        var p: PsiElement? = element.parent
        while (p != null && p !is KtFile) {
            if (stopAtStringTemplate && p is KtStringTemplateExpression) {
                return null
            }

            if (p is KtDeclaration && p !is KtFunctionLiteral) {
                return null
            }

            val call = argumentCall(p, child)
            if (call != null) {
                return calleeKeyOf(call)
            }

            child = p
            p = p.parent
        }

        return null
    }

    /**
     * Every call [element]'s value flows into within its statement (and across up to [MAX_LOCAL_VAL_HOPS]
     * local immutable `val`s that hold a measured duration), innermost first: as an argument, through
     * operators and time/numeric external calls (`assertThat(Duration.ofNanos(System.nanoTime() - start))`),
     * or as a receiver (`Instant.now().plus(ttl)`). Stops at string templates and non-time/project calls so
     * domain calls like `repo.revoke(id, System.currentTimeMillis()).shouldBeRight()` do not reach assertions.
     */
    private fun KaSession.flowsInto(element: KtElement): List<String> {
        val out = LinkedHashSet<String>()
        val visitedProps = LinkedHashSet<KtProperty>()
        collectFlows(element, hops = 0, measuredDuration = false, visitedProps = visitedProps, out = out)
        return out.toList()
    }

    private fun KaSession.collectFlows(
        element: KtElement,
        hops: Int,
        measuredDuration: Boolean,
        visitedProps: MutableSet<KtProperty>,
        out: MutableSet<String>,
    ) {
        var sawSubtraction = false
        var sawDurationCall = measuredDuration || isDurationCallee(calleeKeyOf(element))
        var child: PsiElement = element
        var p: PsiElement? = element.parent
        while (p != null && !endsStatement(p)) {
            if (p is KtStringTemplateExpression) {
                return
            }

            if (p is KtBinaryExpression && p.operationToken == KtTokens.MINUS) {
                sawSubtraction = true
            }

            val step = stepFlow(p, child, out)
            if (step == FlowStep.STOP) {
                return
            }

            if (step == FlowStep.DURATION_PROPAGATE) {
                sawDurationCall = true
            }

            child = p
            p = p.parent
        }

        val prop = p as? KtProperty ?: return
        val isMeasuredDuration = sawSubtraction || sawDurationCall
        if (child == prop.initializer && hops < MAX_LOCAL_VAL_HOPS && isMeasuredDuration) {
            followLocalProperty(prop, hops, visitedProps, out)
        }
    }

    private fun KaSession.stepFlow(p: PsiElement, child: PsiElement, out: MutableSet<String>): FlowStep {
        val call = argumentCall(p, child)
        if (call != null) {
            return stepArgumentCall(p, call, out)
        }

        if (p is KtQualifiedExpression && child == p.receiverExpression) {
            return stepQualifiedReceiver(p, out)
        }

        if (p is KtBinaryExpression && p.operationToken == KtTokens.PLUS && !isTimeOrNumberType(p.expressionType)) {
            return FlowStep.STOP
        }

        return FlowStep.PROPAGATE
    }

    private fun KaSession.stepArgumentCall(p: PsiElement, call: KtElement, out: MutableSet<String>): FlowStep {
        val key = calleeKeyOf(call)
        if (key != null) {
            out += key
            if (key.startsWith(EXT_PREFIX)) {
                for (recvCall in receiverCalls(call)) {
                    calleeKeyOf(recvCall)?.let { out += it }
                }
            }
        }

        val qualified = (call.parent as? KtQualifiedExpression)?.takeIf { it.selectorExpression == call }
        val expr = (p as? KtExpression) ?: qualified ?: (call as? KtExpression) ?: return FlowStep.STOP
        if (!shouldPropagateClockFlow(expr, call, key)) {
            return FlowStep.STOP
        }

        return if (isDurationCallee(key)) FlowStep.DURATION_PROPAGATE else FlowStep.PROPAGATE
    }

    private fun KaSession.stepQualifiedReceiver(qualified: KtQualifiedExpression, out: MutableSet<String>): FlowStep {
        val selector = qualified.selectorExpression as? KtCallExpression
        if (selector == null) {
            return if (isTimeOrNumberType(qualified.expressionType)) FlowStep.PROPAGATE else FlowStep.STOP
        }

        val key = calleeKeyOf(selector)
        if (key != null) {
            out += key
        }

        if (!shouldPropagateClockFlow(qualified, selector, key)) {
            return FlowStep.STOP
        }

        return if (isDurationCallee(key)) FlowStep.DURATION_PROPAGATE else FlowStep.PROPAGATE
    }

    private fun KaSession.followLocalProperty(
        prop: KtProperty,
        hops: Int,
        visitedProps: MutableSet<KtProperty>,
        out: MutableSet<String>,
    ) {
        if (!prop.isLocal || prop.isVar || prop.initializer == null) {
            return
        }

        val propSymbol = prop.symbol
        if (!isTimeOrNumberType(propSymbol.returnType) || !visitedProps.add(prop)) {
            return
        }

        for (ref in laterUsesOf(prop, propSymbol)) {
            collectFlows(ref, hops + 1, measuredDuration = true, visitedProps = visitedProps, out = out)
        }
    }

    private fun KaSession.calleeKeyOf(call: KtElement): String? =
        argumentCallCache.getOrPut(call) { symbolResolver.calleeKey(this, call).orEmpty() }.ifEmpty { null }
}

private fun endsStatement(p: PsiElement): Boolean = p is KtBlockExpression || p is KtDeclaration || p is KtFile

/** The call whose argument [child] is, as an element directly under [p]. */
private fun argumentCall(p: PsiElement, child: PsiElement): KtElement? = when (p) {
    is KtValueArgument -> if (child == p.getArgumentExpression()) {
        (p.parent as? KtValueArgumentList)?.parent as? KtCallElement ?: p.parent as? KtCallElement
    } else {
        null
    }

    is KtBinaryExpression ->
        p.operationReference.takeIf { child != it && p.operationToken == KtTokens.IDENTIFIER }

    is KtTypeArgumentList -> p.parent as? KtCallElement

    else -> null
}

/** The calls in [call]'s receiver chain, nearest first: `isNotNull()` and `assertThat(x)` for `isAfter(…)`. */
private fun receiverCalls(call: KtElement): List<KtCallExpression> {
    val qualified = call.parent as? KtQualifiedExpression
    if (qualified?.selectorExpression != call) {
        return emptyList()
    }

    val calls = ArrayList<KtCallExpression>()
    var receiver: KtExpression? = qualified.receiverExpression
    while (receiver != null) {
        receiver = when (receiver) {
            is KtQualifiedExpression -> {
                (receiver.selectorExpression as? KtCallExpression)?.let { calls += it }
                receiver.receiverExpression
            }

            is KtCallExpression -> {
                calls += receiver
                null
            }

            else -> null
        }
    }

    return calls
}

/** True when [call]'s result keeps carrying clock/duration flow outward to enclosing calls. */
private fun KaSession.shouldPropagateClockFlow(expr: KtExpression, call: KtElement, calleeKey: String?): Boolean {
    if (calleeKey == null || !calleeKey.startsWith(EXT_PREFIX)) {
        return false
    }

    val resultType = expr.expressionType ?: return false
    if (isTimeOrNumberType(resultType)) {
        return true
    }

    if (typeFqName(resultType) != "kotlin.Boolean") {
        return false
    }

    return isTimeOrNumberType(receiverTypeOfCall(call))
}

private fun KaSession.receiverTypeOfCall(call: KtElement): KaType? {
    val qualified = call.parent as? KtQualifiedExpression
    if (qualified?.selectorExpression == call) {
        return qualified.receiverExpression.expressionType
    }

    val resolved = (call as? KtCallElement)?.resolveToCall()?.successfulFunctionCallOrNull() ?: return null
    return (resolved.dispatchReceiver ?: resolved.extensionReceiver)?.type
}

private fun KaSession.typeFqName(type: KaType?): String? {
    val classType = type?.fullyExpandedType?.lowerBoundIfFlexible() as? KaClassType ?: return null
    return classType.classId.asFqNameString()
}

private fun KaSession.isTimeOrNumberType(type: KaType?): Boolean {
    val fq = typeFqName(type) ?: return false
    return fq in TIME_OR_NUMBER_EXACT || TIME_OR_NUMBER_PREFIXES.any { fq.startsWith(it) }
}

private fun isDurationCallee(key: String?): Boolean = key != null && key.substringAfterLast('.') in DURATION_CALL_NAMES

private fun KaSession.laterUsesOf(prop: KtProperty, propSymbol: KaVariableSymbol): List<KtNameReferenceExpression> {
    val propName = prop.name ?: return emptyList()
    val block = prop.parent as? KtBlockExpression ?: return emptyList()
    val statements = block.statements
    val startIndex = statements.indexOf(prop)
    if (startIndex < 0) {
        return emptyList()
    }

    val uses = ArrayList<KtNameReferenceExpression>()
    for (stmt in statements.subList(startIndex + 1, statements.size)) {
        for (ref in PsiTreeUtil.collectElementsOfType(stmt, KtNameReferenceExpression::class.java)) {
            val isSelector = (ref.parent as? KtQualifiedExpression)?.selectorExpression == ref
            if (ref.getReferencedName() == propName && !isSelector &&
                ref.mainReference.resolveToSymbol() == propSymbol
            ) {
                uses += ref
            }
        }
    }

    return uses
}

package io.pfaulabs.kotachi.semantic

import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.resolution.KaFunctionCall
import org.jetbrains.kotlin.analysis.api.resolution.KaImplicitReceiverValue
import org.jetbrains.kotlin.analysis.api.resolution.successfulFunctionCallOrNull
import org.jetbrains.kotlin.analysis.api.resolution.symbol
import org.jetbrains.kotlin.analysis.api.symbols.KaClassKind
import org.jetbrains.kotlin.analysis.api.symbols.KaClassLikeSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaClassSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaConstructorSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaJavaFieldSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaLocalVariableSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaNamedClassSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaNamedFunctionSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaPropertySymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaSamConstructorSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaValueParameterSymbol
import org.jetbrains.kotlin.analysis.api.types.KaClassType
import org.jetbrains.kotlin.analysis.api.types.KaFunctionType
import org.jetbrains.kotlin.analysis.api.types.KaType
import org.jetbrains.kotlin.idea.references.mainReference
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtCallableReferenceExpression
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtPsiUtil
import org.jetbrains.kotlin.psi.KtReturnExpression
import org.jetbrains.kotlin.psi.KtSuperExpression
import org.jetbrains.kotlin.psi.KtThisExpression
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType

private val JAVA_FUNCTIONAL_INTERFACES = setOf(
    "java.lang.Runnable",
    "java.util.concurrent.Callable",
)

private val IGNORED_RECEIVER_TYPES = setOf(
    "kotlin.Any",
    "java.lang.Object",
    "kotlin.Array",
    "kotlin.Boolean",
    "kotlin.Byte",
    "kotlin.Char",
    "kotlin.Short",
    "kotlin.Int",
    "kotlin.Long",
    "kotlin.Float",
    "kotlin.Double",
    "kotlin.Unit",
    "kotlin.Nothing",
)

/** True when [type] (unwrapping typealiases and platform flexibility) is a Kotlin function or SAM interface type. */
internal fun KaSession.isFunctionalType(type: KaType): Boolean {
    val expanded = type.fullyExpandedType.lowerBoundIfFlexible()
    if (expanded is KaFunctionType) {
        return true
    }

    val classSymbol = (expanded as? KaClassType)?.symbol as? KaNamedClassSymbol ?: return false
    return isFunctionalClass(classSymbol)
}

private fun isFunctionalClass(classSymbol: KaNamedClassSymbol): Boolean {
    if (classSymbol.classKind != KaClassKind.INTERFACE) {
        return false
    }

    if (classSymbol.isFun) {
        return true
    }

    val fqName = classSymbol.classId?.asFqNameString().orEmpty()
    return fqName.startsWith("java.util.function.") ||
        fqName in JAVA_FUNCTIONAL_INTERFACES ||
        classSymbol.annotations.any { it.classId?.asFqNameString() == "java.lang.FunctionalInterface" }
}

/**
 * Classifies arguments of a project class constructor call that are bound instance method references
 * (`link::ready`, `this::flush`, `this.db::write`) or pure forwarding lambdas (`{ link.send(it) }`),
 * returning empty unless at least two functional parameters receive bound methods at this call site.
 */
internal fun extractBoundMethodArgs(
    session: KaSession,
    element: KtElement,
    symbol: KaSymbol,
    decl: Decl?,
): List<BoundMethodArg> {
    val ctor = symbol as? KaConstructorSymbol ?: return emptyList()
    val call = element.parent as? KtCallExpression ?: return emptyList()
    if (decl == null || !hasMultipleFunctionalParams(decl)) {
        return emptyList()
    }

    return with(session) {
        val resolved = call.resolveToCall()?.successfulFunctionCallOrNull() ?: return emptyList()
        val parameters = ctor.valueParameters
        val found = ArrayList<BoundMethodArg>()
        for ((expression, signature) in resolved.valueArgumentMapping) {
            val index = parameters.indexOfFirst { it.name == signature.symbol.name }
            if (index in decl.params.indices && decl.params[index].isFunctional) {
                BoundMethodClassifier.classifyArg(this, index, expression)?.let { found += it }
            }
        }

        if (found.size < 2) emptyList() else found.sortedBy { it.param }
    }
}

private fun hasMultipleFunctionalParams(decl: Decl): Boolean =
    decl.kind == DeclKind.CLASS && decl.params.count { it.isFunctional } >= 2

private data class ReceiverInfo(val key: String, val typeFq: String)

private object BoundMethodClassifier {
    fun classifyArg(session: KaSession, paramIndex: Int, raw: KtExpression): BoundMethodArg? = with(session) {
        val expr = unwrapSamCall(KtPsiUtil.safeDeparenthesize(raw))
        when (expr) {
            is KtCallableReferenceExpression -> classifyCallableRef(paramIndex, expr)
            is KtLambdaExpression -> classifyForwardingLambda(paramIndex, expr)
            else -> null
        }
    }

    /** Unwraps SAM constructor wrappers like `BooleanSupplier { link.ready() }` or `Function(link::send)`. */
    private fun KaSession.unwrapSamCall(expr: KtExpression): KtExpression {
        val call = expr as? KtCallExpression ?: return expr
        val singleArg = call.valueArguments.singleOrNull()?.getArgumentExpression() ?: return expr
        val callee = call.resolveToCall()?.successfulFunctionCallOrNull()?.symbol
        return if (callee is KaSamConstructorSymbol) KtPsiUtil.safeDeparenthesize(singleArg) else expr
    }

    private fun KaSession.classifyCallableRef(paramIndex: Int, expr: KtCallableReferenceExpression): BoundMethodArg? {
        val callee = expr.callableReference.mainReference.resolveToSymbol() as? KaNamedFunctionSymbol ?: return null
        if (!isInstanceMethod(callee)) {
            return null
        }

        val receiverExpr = expr.receiverExpression?.let { KtPsiUtil.safeDeparenthesize(it) }
        val receiver = if (receiverExpr != null) {
            ReceiverResolver.resolve(this, receiverExpr, emptySet())
        } else {
            ReceiverResolver.resolveImplicitThis(this, expr, callee)
        } ?: return null

        return BoundMethodArg(paramIndex, receiver.key, receiver.typeFq, callee.name.asString())
    }

    private fun KaSession.classifyForwardingLambda(paramIndex: Int, lambda: KtLambdaExpression): BoundMethodArg? {
        val anon = lambda.functionLiteral.symbol
        if (anon.receiverParameter != null) {
            return null
        }

        val (explicitReceiver, innerCall) = singleCallInLambda(lambda) ?: return null
        val innerResolved = innerCall.resolveToCall()?.successfulFunctionCallOrNull() ?: return null
        val callee = innerResolved.symbol as? KaNamedFunctionSymbol ?: return null
        val lambdaParams = anon.valueParameters
        if (!isInstanceMethod(callee) || !matchesLambdaParams(innerCall, innerResolved, callee, lambdaParams)) {
            return null
        }

        val receiver = lambdaReceiver(explicitReceiver, innerResolved, lambdaParams) ?: return null
        return BoundMethodArg(paramIndex, receiver.key, receiver.typeFq, callee.name.asString())
    }

    private fun KaSession.lambdaReceiver(
        explicitReceiver: KtExpression?,
        innerResolved: KaFunctionCall<*>,
        lambdaParams: List<KaValueParameterSymbol>,
    ): ReceiverInfo? {
        if (explicitReceiver != null) {
            return ReceiverResolver.resolve(this, KtPsiUtil.safeDeparenthesize(explicitReceiver), lambdaParams.toSet())
        }

        val implicit = innerResolved.dispatchReceiver as? KaImplicitReceiverValue ?: return null
        return ReceiverResolver.receiverTypeFq(this, implicit.type)?.let { ReceiverInfo("this:$it", it) }
    }

    private fun singleCallInLambda(lambda: KtLambdaExpression): Pair<KtExpression?, KtCallExpression>? {
        val stmt = lambda.bodyExpression?.statements?.singleOrNull() ?: return null
        val unwrapped = KtPsiUtil.safeDeparenthesize(stmt)
        val inner = if (unwrapped is KtReturnExpression) unwrapped.returnedExpression else unwrapped
        return when (val body = inner?.let { KtPsiUtil.safeDeparenthesize(it) }) {
            is KtDotQualifiedExpression ->
                (body.selectorExpression as? KtCallExpression)?.let { body.receiverExpression to it }

            is KtCallExpression -> null to body

            else -> null
        }
    }

    private fun KaSession.matchesLambdaParams(
        call: KtCallExpression,
        resolved: KaFunctionCall<*>,
        callee: KaNamedFunctionSymbol,
        lambdaParams: List<KaValueParameterSymbol>,
    ): Boolean {
        val callArgs = call.valueArguments
        if (callArgs.size != lambdaParams.size || callArgs.size > callee.valueParameters.size) {
            return false
        }

        for (i in lambdaParams.indices) {
            val arg = callArgs[i]
            val rawExpr = arg.getArgumentExpression() ?: return false
            if (arg.isSpread) {
                return false
            }

            val ref = KtPsiUtil.safeDeparenthesize(rawExpr) as? KtNameReferenceExpression ?: return false
            if (ref.mainReference.resolveToSymbol() != lambdaParams[i]) {
                return false
            }

            if (resolved.valueArgumentMapping[rawExpr]?.symbol != callee.valueParameters[i]) {
                return false
            }
        }

        return true
    }

    private fun KaSession.isInstanceMethod(symbol: KaNamedFunctionSymbol): Boolean {
        val owner = symbol.containingDeclaration as? KaClassSymbol ?: return false
        return !symbol.isStatic && owner.classKind != KaClassKind.COMPANION_OBJECT
    }
}

private object ReceiverResolver {
    fun resolve(session: KaSession, expr: KtExpression, excludedParams: Set<KaValueParameterSymbol>): ReceiverInfo? =
        with(session) {
            val type = expr.expressionType ?: return null
            val typeFq = receiverTypeFq(this, type) ?: return null
            val key = receiverKey(expr, typeFq, excludedParams) ?: return null
            ReceiverInfo(key, typeFq)
        }

    fun resolveImplicitThis(session: KaSession, expr: KtElement, callee: KaNamedFunctionSymbol): ReceiverInfo? =
        with(session) {
            val owner = callee.containingDeclaration as? KaClassSymbol ?: return null
            val enclosing = generateSequence(expr.getStrictParentOfType<KtClassOrObject>()) {
                it.getStrictParentOfType<KtClassOrObject>()
            }.mapNotNull { it.symbol as? KaNamedClassSymbol }.firstOrNull { cls ->
                cls == owner || cls.isSubClassOf(owner)
            } ?: (owner as? KaNamedClassSymbol) ?: return null
            val typeFq = classReceiverTypeFq(this, enclosing) ?: return null
            ReceiverInfo("this:$typeFq", typeFq)
        }

    fun receiverTypeFq(session: KaSession, type: KaType): String? = with(session) {
        if (isFunctionalType(type)) {
            return null
        }

        val expanded = type.fullyExpandedType.lowerBoundIfFlexible() as? KaClassType ?: return null
        val classSymbol = expanded.symbol as? KaNamedClassSymbol ?: return null
        classReceiverTypeFq(this, classSymbol)
    }

    private fun classReceiverTypeFq(session: KaSession, classSymbol: KaNamedClassSymbol): String? = with(session) {
        if (classSymbol.classKind == KaClassKind.COMPANION_OBJECT || isFunctionalClass(classSymbol)) {
            return null
        }

        val fqName = classSymbol.classId?.asFqNameString() ?: return null
        fqName.takeUnless {
            it in IGNORED_RECEIVER_TYPES ||
                it.startsWith("kotlin.Function") ||
                it.startsWith("kotlin.coroutines.SuspendFunction") ||
                it.startsWith("kotlin.reflect.KFunction") ||
                it.startsWith("java.util.function.")
        }
    }

    private fun KaSession.receiverKey(
        expr: KtExpression,
        typeFq: String,
        excludedParams: Set<KaValueParameterSymbol>,
    ): String? = when (expr) {
        is KtThisExpression -> "this:$typeFq"
        is KtSuperExpression -> "super:$typeFq"
        is KtNameReferenceExpression -> nameReceiverKey(expr, excludedParams)
        is KtDotQualifiedExpression -> dotReceiverKey(expr, excludedParams)
        else -> null
    }

    private fun KaSession.nameReceiverKey(
        expr: KtNameReferenceExpression,
        excludedParams: Set<KaValueParameterSymbol>,
    ): String? = when (val sym = expr.mainReference.resolveToSymbol()) {
        is KaClassLikeSymbol -> null
        is KaValueParameterSymbol -> if (sym in excludedParams) null else "var:${sym.name.asString()}"
        is KaLocalVariableSymbol -> "var:${sym.name.asString()}"
        is KaPropertySymbol, is KaJavaFieldSymbol -> memberReceiverKey(sym)
        else -> null
    }

    private fun KaSession.dotReceiverKey(
        expr: KtDotQualifiedExpression,
        excludedParams: Set<KaValueParameterSymbol>,
    ): String? {
        val selector = expr.selectorExpression as? KtNameReferenceExpression ?: return null
        val propKey = memberReceiverKey(selector.mainReference.resolveToSymbol()) ?: return null
        val base = KtPsiUtil.safeDeparenthesize(expr.receiverExpression)
        if (base is KtThisExpression) {
            return propKey
        }

        val baseType = base.expressionType?.let { receiverTypeFq(this, it) } ?: return null
        val baseKey = receiverKey(base, baseType, excludedParams) ?: return null
        return "$baseKey.${selector.getReferencedName()}"
    }

    private fun KaSession.memberReceiverKey(symbol: KaSymbol?): String? = when (symbol) {
        is KaPropertySymbol -> {
            val owner = symbol.containingDeclaration as? KaClassSymbol
            if (owner == null || symbol.isStatic || owner.classKind == KaClassKind.COMPANION_OBJECT) {
                null
            } else {
                "prop:${symbol.callableId?.asSingleFqName()?.asString() ?: symbol.name.asString()}"
            }
        }

        is KaJavaFieldSymbol -> if (symbol.isStatic) {
            null
        } else {
            "prop:${symbol.callableId?.asSingleFqName()?.asString() ?: symbol.name.asString()}"
        }

        else -> null
    }
}

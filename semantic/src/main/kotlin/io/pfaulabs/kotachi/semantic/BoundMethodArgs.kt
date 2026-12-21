package io.pfaulabs.kotachi.semantic

import com.intellij.psi.PsiElement
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.resolution.KaImplicitReceiverValue
import org.jetbrains.kotlin.analysis.api.resolution.successfulFunctionCallOrNull
import org.jetbrains.kotlin.analysis.api.resolution.symbol
import org.jetbrains.kotlin.analysis.api.symbols.KaClassKind
import org.jetbrains.kotlin.analysis.api.symbols.KaClassSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaConstructorSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaJavaFieldSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaKotlinPropertySymbol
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
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtAnnotationEntry
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtCallableReferenceExpression
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtDestructuringDeclaration
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtForExpression
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtPsiUtil
import org.jetbrains.kotlin.psi.KtSafeQualifiedExpression
import org.jetbrains.kotlin.psi.KtSuperExpression
import org.jetbrains.kotlin.psi.KtThisExpression
import org.jetbrains.kotlin.psi.KtTypeReference
import org.jetbrains.kotlin.psi.KtUnaryExpression
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType
import java.util.TreeSet

private val JAVA_FUNCTIONAL_INTERFACES = setOf(
    "java.lang.Runnable",
    "java.util.concurrent.Callable",
)

private val IGNORED_RECEIVER_TYPES = setOf(
    "java.lang.Boolean",
    "java.lang.Byte",
    "java.lang.CharSequence",
    "java.lang.Character",
    "java.lang.Class",
    "java.lang.Double",
    "java.lang.Enum",
    "java.lang.Float",
    "java.lang.Integer",
    "java.lang.Iterable",
    "java.lang.Long",
    "java.lang.Math",
    "java.lang.Number",
    "java.lang.Object",
    "java.lang.Short",
    "java.lang.String",
    "java.lang.System",
    "java.math.BigDecimal",
    "java.math.BigInteger",
    "java.util.Collection",
    "java.util.List",
    "java.util.Map",
    "java.util.Optional",
    "java.util.Set",
    "java.util.UUID",
    "kotlinx.coroutines.Dispatchers",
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
 * Classifies arguments of a project class constructor call that are bound member references
 * (`link::ready`, `this::flush`, `this.db::write`, `Registry::worlds`) or lambdas whose body reaches
 * a single collaborator instance or Kotlin `object` (forwarding or adapting), returning empty unless
 * at least two functional parameters receive bound arguments at this call site.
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
        for ([expression, signature] in resolved.valueArgumentMapping) {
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
        when (val expr = unwrapSamCall(KtPsiUtil.safeDeparenthesize(raw))) {
            is KtCallableReferenceExpression -> classifyCallableRef(paramIndex, expr)
            is KtLambdaExpression -> classifyLambda(paramIndex, expr)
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
        val target = expr.callableReference.mainReference.resolveToSymbol() ?: return null
        val memberName = memberTargetName(target) ?: return null
        val receiverExpr = expr.receiverExpression?.let { KtPsiUtil.safeDeparenthesize(it) }
        val (key, typeFq) = if (receiverExpr != null) {
            ReceiverResolver.resolve(this, receiverExpr, emptySet())
        } else {
            ReceiverResolver.resolveImplicitThis(this, expr, target)
        } ?: return null

        return BoundMethodArg(paramIndex, key, typeFq, memberName)
    }

    private fun KaSession.classifyLambda(paramIndex: Int, lambda: KtLambdaExpression): BoundMethodArg? {
        val anon = lambda.functionLiteral.symbol
        if (anon.receiverParameter != null) {
            return null
        }

        val body = lambda.bodyExpression ?: return null
        if (body.statements.isEmpty()) {
            return null
        }

        val collector = LambdaCollaboratorCollector(this, anon.valueParameters)
        collector.visit(body)
        return collector.toBoundMethodArg(paramIndex)
    }

    fun KaSession.memberTargetName(symbol: KaSymbol): String? = when (symbol) {
        is KaNamedFunctionSymbol -> if (isMemberCallable(symbol)) symbol.name.asString() else null
        is KaPropertySymbol -> if (isMemberProperty(symbol)) symbol.name.asString() else null
        is KaJavaFieldSymbol -> if (!symbol.isStatic) symbol.name.asString() else null
        else -> null
    }

    fun KaSession.isMemberCallable(symbol: KaNamedFunctionSymbol): Boolean {
        val owner = symbol.containingDeclaration as? KaClassSymbol ?: return false
        return !symbol.isStatic && owner.classKind != KaClassKind.COMPANION_OBJECT
    }

    fun KaSession.isMemberProperty(symbol: KaPropertySymbol): Boolean {
        val owner = symbol.containingDeclaration as? KaClassSymbol ?: return false
        return !symbol.isStatic && owner.classKind != KaClassKind.COMPANION_OBJECT
    }
}

/**
 * Walks a lambda body and succeeds only when every external collaborator accessed or captured inside
 * it resolves to the same receiver instance or Kotlin `object`, with at least one member access.
 */
private class LambdaCollaboratorCollector(private val session: KaSession, initialLocals: Collection<KaSymbol>) {
    private val locals = LinkedHashSet(initialLocals)
    private var collaborator: ReceiverInfo? = null
    private val members = TreeSet<String>()
    private var aborted = false

    fun toBoundMethodArg(paramIndex: Int): BoundMethodArg? {
        val target = collaborator
        if (aborted || target == null || members.isEmpty()) {
            return null
        }

        return BoundMethodArg(paramIndex, target.key, target.typeFq, members.first())
    }

    fun visit(element: PsiElement) {
        if (aborted || element is KtTypeReference || element is KtAnnotationEntry) {
            return
        }

        when (element) {
            is KtDotQualifiedExpression -> visitDotQualified(element)

            is KtSafeQualifiedExpression -> visitSafeQualified(element)

            is KtCallableReferenceExpression -> visitCallableRef(element)

            is KtCallExpression -> visitUnqualifiedCall(element)

            is KtBinaryExpression, is KtUnaryExpression -> visitMutation(element)

            is KtLambdaExpression,
            is KtNamedFunction,
            is KtProperty,
            is KtDestructuringDeclaration,
            is KtForExpression,
            -> visitLocalScope(element)

            is KtThisExpression, is KtNameReferenceExpression -> visitLeafRef(element)

            else -> visitChildren(element)
        }
    }

    private fun visitChildren(element: PsiElement) {
        var child = element.firstChild
        while (child != null && !aborted) {
            visit(child)
            child = child.nextSibling
        }
    }

    private fun visitDotQualified(expr: KtDotQualifiedExpression) {
        with(session) {
            val selector = expr.selectorExpression
            val selectorSym = (selector as? KtNameReferenceExpression)?.mainReference?.resolveToSymbol()
            val objectRef = selectorSym as? KaNamedClassSymbol
            if (objectRef != null && objectRef.classKind == KaClassKind.OBJECT) {
                ReceiverResolver.objectReceiverInfo(objectRef)?.let { record(it, member = null) }
                return
            }

            val recv = KtPsiUtil.safeDeparenthesize(expr.receiverExpression)
            val recvInfo = ReceiverResolver.resolve(this, recv, locals)
            if (recvInfo == null) {
                if (isExternalCallCollaborator(this, recv, selector, locals)) {
                    aborted = true
                    return
                }

                visit(recv)
                (selector as? KtCallExpression)?.let { forEachCallArg(it, ::visit) }
                return
            }

            val objectConstRead = recvInfo.key.startsWith("object:") &&
                (selectorSym as? KaKotlinPropertySymbol)?.isConst == true
            if (objectConstRead) {
                return
            }

            val member = dotSelectorMember(this, selector)
            record(recvInfo, member)
            when (selector) {
                is KtCallExpression -> forEachCallArg(selector, ::visit)
                is KtNameReferenceExpression -> Unit
                else -> selector?.let { visit(it) }
            }
        }
    }

    private fun visitSafeQualified(expr: KtSafeQualifiedExpression) {
        with(session) {
            val recv = KtPsiUtil.safeDeparenthesize(expr.receiverExpression)
            if (ReceiverResolver.resolve(this, recv, locals) != null) {
                aborted = true
                return
            }

            visit(recv)
            (expr.selectorExpression as? KtCallExpression)?.let { forEachCallArg(it, ::visit) }
        }
    }

    private fun visitCallableRef(expr: KtCallableReferenceExpression) {
        with(session) {
            val target = expr.callableReference.mainReference.resolveToSymbol() ?: return
            val member = with(BoundMethodClassifier) { memberTargetName(target) } ?: return
            val recv = expr.receiverExpression?.let { KtPsiUtil.safeDeparenthesize(it) }
            val info = if (recv != null) {
                ReceiverResolver.resolve(this, recv, locals)
            } else {
                ReceiverResolver.resolveImplicitThis(this, expr, target)
            } ?: return

            record(info, member)
        }
    }

    private fun visitUnqualifiedCall(call: KtCallExpression) {
        with(session) {
            val resolved = call.resolveToCall()?.successfulFunctionCallOrNull()
            val callee = resolved?.symbol as? KaNamedFunctionSymbol
            if (callee != null && with(BoundMethodClassifier) { isMemberCallable(callee) }) {
                val implicit = resolved.dispatchReceiver as? KaImplicitReceiverValue
                if (implicit != null && implicit.symbol is KaClassSymbol) {
                    ReceiverResolver.receiverTypeFq(this, implicit.type)?.let { fq ->
                        record(ReceiverInfo("this:$fq", fq), callee.name.asString())
                    }
                }
            }

            val calleeExpr = call.calleeExpression
            if (calleeExpr != null && calleeExpr !is KtNameReferenceExpression) {
                visit(calleeExpr)
            }

            forEachCallArg(call, ::visit)
        }
    }

    private fun visitMutation(element: PsiElement) {
        val [target, rhs] = mutatedBareTarget(element)
        if (target == null) {
            visitChildren(element)
            return
        }

        with(session) {
            val sym = target.mainReference.resolveToSymbol()
            if (sym != null && sym !in locals) {
                val info = if (sym is KaPropertySymbol || sym is KaJavaFieldSymbol) {
                    ReceiverResolver.resolveImplicitThis(this, target, sym)
                } else {
                    null
                }
                if (info != null) {
                    record(info, target.getReferencedName())
                } else {
                    aborted = true
                }
            }
        }

        rhs?.let { visit(it) }
    }

    private fun visitLocalScope(element: PsiElement) {
        with(session) {
            when (element) {
                is KtLambdaExpression -> locals += element.functionLiteral.symbol.valueParameters

                is KtNamedFunction -> {
                    locals += element.symbol
                    locals += element.symbol.valueParameters
                }

                is KtProperty -> locals += element.symbol

                is KtDestructuringDeclaration -> element.entries.forEach { locals += it.symbol }

                is KtForExpression -> element.loopParameter?.let { locals += it.symbol }
            }
        }

        visitChildren(element)
    }

    private fun visitLeafRef(expr: KtExpression) {
        with(session) {
            if (expr is KtNameReferenceExpression) {
                val sym = expr.mainReference.resolveToSymbol() ?: return
                if (sym in locals) {
                    return
                }
            }

            ReceiverResolver.resolve(this, expr, locals)?.let { record(it, member = null) }
        }
    }

    private fun record(info: ReceiverInfo, member: String?) {
        val current = collaborator
        if (current == null) {
            collaborator = info
        } else if (current.key != info.key) {
            aborted = true
            return
        }

        if (member != null) {
            members += member
        }
    }
}

private fun forEachCallArg(call: KtCallExpression, action: (KtExpression) -> Unit) {
    for (arg in call.valueArguments) {
        arg.getArgumentExpression()?.let(action)
    }

    for (lambdaArg in call.lambdaArguments) {
        lambdaArg.getLambdaExpression()?.let(action)
    }
}

private fun mutatedBareTarget(element: PsiElement): Pair<KtNameReferenceExpression?, KtExpression?> = when (element) {
    is KtBinaryExpression -> {
        val left = if (element.operationToken in KtTokens.ALL_ASSIGNMENTS) {
            element.left?.let { KtPsiUtil.safeDeparenthesize(it) } as? KtNameReferenceExpression
        } else {
            null
        }
        left to element.right
    }

    is KtUnaryExpression -> {
        val isMutation = element.operationToken == KtTokens.PLUSPLUS || element.operationToken == KtTokens.MINUSMINUS
        val base = if (isMutation) {
            element.baseExpression?.let { KtPsiUtil.safeDeparenthesize(it) } as? KtNameReferenceExpression
        } else {
            null
        }
        base to null
    }

    else -> null to null
}

private fun isExternalCallCollaborator(
    session: KaSession,
    recv: KtExpression,
    selector: KtExpression?,
    locals: Set<KaSymbol>,
): Boolean {
    val isCallResult = recv is KtCallExpression ||
        (recv is KtDotQualifiedExpression && recv.selectorExpression is KtCallExpression)
    if (!isCallResult) {
        return false
    }

    return with(session) {
        val type = recv.expressionType ?: return false
        if (ReceiverResolver.receiverTypeFq(this, type) == null) {
            return false
        }

        val root = leftmostReceiver(recv)
        val rootSym = (root as? KtNameReferenceExpression)?.mainReference?.resolveToSymbol()
        if (rootSym != null && rootSym in locals) {
            return false
        }

        val chainedOnCollaborator = ReceiverResolver.resolve(this, root, locals) != null &&
            isAllowedChainSelector(this, type, selector)
        !chainedOnCollaborator
    }
}

private fun isAllowedChainSelector(session: KaSession, recvType: KaType, selector: KtExpression?): Boolean {
    if (selector is KtNameReferenceExpression) {
        return true
    }

    val call = selector as? KtCallExpression ?: return false
    return with(session) {
        val callee = call.resolveToCall()?.successfulFunctionCallOrNull()?.symbol ?: return false
        if (callee.callableId?.classId == null) {
            return true
        }

        val recvClass = (recvType.fullyExpandedType.lowerBoundIfFlexible() as? KaClassType)?.symbol
            as? KaNamedClassSymbol
        recvClass != null && (recvClass.isData || recvClass.isInline)
    }
}

private fun leftmostReceiver(expr: KtExpression): KtExpression {
    var current = KtPsiUtil.safeDeparenthesize(expr)
    while (current is KtDotQualifiedExpression) {
        current = KtPsiUtil.safeDeparenthesize(current.receiverExpression)
    }

    return current
}

private fun dotSelectorMember(session: KaSession, selector: KtExpression?): String? = with(session) {
    val target = when (selector) {
        is KtCallExpression -> selector.resolveToCall()?.successfulFunctionCallOrNull()?.symbol
        is KtNameReferenceExpression -> selector.mainReference.resolveToSymbol()
        else -> null
    } ?: return null
    with(BoundMethodClassifier) { memberTargetName(target) }
}

private object ReceiverResolver {
    fun resolve(session: KaSession, expr: KtExpression, excludedSymbols: Set<KaSymbol>): ReceiverInfo? = with(session) {
        val type = expr.expressionType ?: return null
        val typeFq = receiverTypeFq(this, type) ?: return null
        val key = receiverKey(expr, typeFq, excludedSymbols) ?: return null
        ReceiverInfo(key, typeFq)
    }

    fun resolveImplicitThis(session: KaSession, expr: KtElement, target: KaSymbol): ReceiverInfo? = with(session) {
        val owner = target.containingDeclaration as? KaClassSymbol ?: return null
        val enclosing = generateSequence(expr.getStrictParentOfType<KtClassOrObject>()) {
            it.getStrictParentOfType<KtClassOrObject>()
        }.mapNotNull { it.symbol as? KaNamedClassSymbol }.firstOrNull { cls ->
            cls == owner || cls.isSubClassOf(owner)
        } ?: (owner as? KaNamedClassSymbol) ?: return null
        val typeFq = classReceiverTypeFq(enclosing) ?: return null
        ReceiverInfo("this:$typeFq", typeFq)
    }

    fun objectReceiverInfo(symbol: KaNamedClassSymbol): ReceiverInfo? {
        if (symbol.classKind != KaClassKind.OBJECT) {
            return null
        }

        val fqName = classReceiverTypeFq(symbol) ?: return null
        return ReceiverInfo("object:$fqName", fqName)
    }

    fun receiverTypeFq(session: KaSession, type: KaType): String? = with(session) {
        val expanded = type.fullyExpandedType.lowerBoundIfFlexible()
        if (expanded is KaFunctionType) {
            return null
        }

        val classSymbol = (expanded as? KaClassType)?.symbol as? KaNamedClassSymbol ?: return null
        classReceiverTypeFq(classSymbol)
    }

    private fun classReceiverTypeFq(classSymbol: KaNamedClassSymbol): String? {
        val excludedKind = classSymbol.classKind == KaClassKind.COMPANION_OBJECT ||
            classSymbol.classKind == KaClassKind.ENUM_CLASS
        if (excludedKind || classSymbol.isInline || isFunctionalClass(classSymbol)) {
            return null
        }

        val fqName = classSymbol.classId?.asFqNameString() ?: return null
        return fqName.takeUnless {
            it.startsWith("kotlin.") ||
                it.startsWith("java.time.") ||
                it in IGNORED_RECEIVER_TYPES
        }
    }

    private fun KaSession.receiverKey(expr: KtExpression, typeFq: String, excludedSymbols: Set<KaSymbol>): String? =
        when (expr) {
            is KtThisExpression -> "this:$typeFq"
            is KtSuperExpression -> "super:$typeFq"
            is KtNameReferenceExpression -> nameReceiverKey(expr, excludedSymbols)
            is KtDotQualifiedExpression -> dotReceiverKey(expr, excludedSymbols)
            else -> null
        }

    private fun KaSession.nameReceiverKey(expr: KtNameReferenceExpression, excludedSymbols: Set<KaSymbol>): String? {
        val sym = expr.mainReference.resolveToSymbol() ?: return null
        if (sym in excludedSymbols) {
            return null
        }

        return when (sym) {
            is KaValueParameterSymbol -> "var:${sym.name.asString()}"
            is KaLocalVariableSymbol -> "var:${sym.name.asString()}"
            is KaNamedClassSymbol -> objectReceiverInfo(sym)?.key
            is KaPropertySymbol, is KaJavaFieldSymbol -> memberReceiverKey(sym)
            else -> null
        }
    }

    private fun KaSession.dotReceiverKey(expr: KtDotQualifiedExpression, excludedSymbols: Set<KaSymbol>): String? {
        val selector = expr.selectorExpression as? KtNameReferenceExpression ?: return null
        val selectorSym = selector.mainReference.resolveToSymbol()
        if (selectorSym is KaNamedClassSymbol) {
            return objectReceiverInfo(selectorSym)?.key
        }

        val propKey = memberReceiverKey(selectorSym) ?: return null
        val base = KtPsiUtil.safeDeparenthesize(expr.receiverExpression)
        if (base is KtThisExpression) {
            return propKey
        }

        val baseType = base.expressionType?.let { receiverTypeFq(this, it) } ?: return null
        val baseKey = receiverKey(base, baseType, excludedSymbols) ?: return null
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

package io.pfaulabs.kotachi.semantic

import com.intellij.psi.PsiElement
import com.intellij.psi.PsiRecursiveElementWalkingVisitor
import com.intellij.psi.util.PsiTreeUtil
import io.pfaulabs.deslop.jvm.scan.ExternalResourceScanner
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.resolution.KaFunctionCall
import org.jetbrains.kotlin.analysis.api.resolution.KaSimpleCall
import org.jetbrains.kotlin.analysis.api.resolution.successfulFunctionCallOrNull
import org.jetbrains.kotlin.analysis.api.resolution.successfulVariableAccessCall
import org.jetbrains.kotlin.analysis.api.resolution.symbol
import org.jetbrains.kotlin.analysis.api.symbols.KaCallableSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaClassSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaFunctionSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaPropertyAccessorSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaSyntheticJavaPropertySymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaValueParameterSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaVariableSymbol
import org.jetbrains.kotlin.analysis.api.types.KaClassType
import org.jetbrains.kotlin.analysis.api.types.KaStarTypeProjection
import org.jetbrains.kotlin.analysis.api.types.KaTypeArgumentWithVariance
import org.jetbrains.kotlin.analysis.api.types.KaTypeParameterType
import org.jetbrains.kotlin.analysis.api.types.KaTypeProjection
import org.jetbrains.kotlin.idea.references.KtReference
import org.jetbrains.kotlin.idea.references.KtSimpleNameReference
import org.jetbrains.kotlin.idea.references.mainReference
import org.jetbrains.kotlin.kdoc.psi.api.KDoc
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.psi.KtAnnotationEntry
import org.jetbrains.kotlin.psi.KtArrayAccessExpression
import org.jetbrains.kotlin.psi.KtBreakExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtCallableReferenceExpression
import org.jetbrains.kotlin.psi.KtClassBody
import org.jetbrains.kotlin.psi.KtClassInitializer
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtCollectionLiteralExpression
import org.jetbrains.kotlin.psi.KtConstructorCalleeExpression
import org.jetbrains.kotlin.psi.KtConstructorDelegationReferenceExpression
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtDestructuringDeclarationEntry
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtEnumEntrySuperclassReferenceExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtFileAnnotationList
import org.jetbrains.kotlin.psi.KtForExpression
import org.jetbrains.kotlin.psi.KtFunctionLiteral
import org.jetbrains.kotlin.psi.KtImportDirective
import org.jetbrains.kotlin.psi.KtLabeledExpression
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtLoopExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtOperationReferenceExpression
import org.jetbrains.kotlin.psi.KtPackageDirective
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtPrimaryConstructor
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtPropertyDelegate
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtReturnExpression
import org.jetbrains.kotlin.psi.KtSecondaryConstructor
import org.jetbrains.kotlin.psi.KtSimpleNameExpression
import org.jetbrains.kotlin.psi.KtStringTemplateExpression
import org.jetbrains.kotlin.psi.KtSuperTypeList
import org.jetbrains.kotlin.psi.KtTypeReference
import org.jetbrains.kotlin.psi.KtUnaryExpression
import org.jetbrains.kotlin.psi.KtUserType
import org.jetbrains.kotlin.psi.KtValueArgument
import org.jetbrains.kotlin.psi.KtValueArgumentName
import org.jetbrains.kotlin.psi.KtWhileExpressionBase
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType
import java.util.IdentityHashMap
import java.util.TreeMap
import java.util.TreeSet

private class FileScope(val unit: UnitModel, val generatedFile: Boolean) {
    private val breaksOutCache = IdentityHashMap<KtForExpression, Boolean>() // determinism: lookup only
    private val returnsOutCache = IdentityHashMap<PsiElement, Boolean>() // determinism: lookup only

    /** A `for` loop that can stop early: it waits for a condition, as a `while` loop does. */
    fun breaksOut(loop: KtForExpression): Boolean = breaksOutCache.getOrPut(loop) {
        PsiTreeUtil.findChildrenOfType(loop.body, KtBreakExpression::class.java).any { exit ->
            val label = exit.getLabelName()
            if (label == null) {
                exit.getStrictParentOfType<KtLoopExpression>() == loop
            } else {
                (loop.parent as? KtLabeledExpression)?.getLabelName() == label
            }
        }
    }

    /** A `for` loop that can stop early by returning out of its enclosing function or outer lambda. */
    fun returnsOut(loop: KtForExpression): Boolean = returnsOutCache.getOrPut(loop) {
        hasOuterReturn(loop, loop.body)
    }

    /** A `repeat { }` body that can stop the loop by returning from its enclosing function or outer lambda. */
    fun returnsOut(body: KtFunctionLiteral): Boolean = returnsOutCache.getOrPut(body) {
        val call = body.getStrictParentOfType<KtCallExpression>() ?: return@getOrPut false
        if (call.calleeExpression?.text != "repeat") {
            return@getOrPut false
        }

        hasOuterReturn(body.parent, body)
    }

    private fun hasOuterReturn(container: PsiElement, body: PsiElement?): Boolean {
        val enclosingFun = container.getStrictParentOfType<KtNamedFunction>()
        return PsiTreeUtil.findChildrenOfType(body, KtReturnExpression::class.java).any { exit ->
            returnsOutOf(container, enclosingFun, exit)
        }
    }

    private fun returnsOutOf(
        container: PsiElement,
        enclosingFun: KtNamedFunction?,
        exit: KtReturnExpression,
    ): Boolean {
        if (exit.getStrictParentOfType<KtNamedFunction>() != enclosingFun) {
            return false
        }

        val label = exit.getLabelName()
        if (label == null || (enclosingFun?.name != null && label == enclosingFun.name)) {
            return true
        }

        var p = exit.parent
        while (p != null && !endsWalk(p)) {
            if (p is KtLambdaExpression && lambdaLabel(p) == label) {
                return !PsiTreeUtil.isAncestor(container, p, false)
            }

            p = p.parent
        }

        return false
    }

    private fun lambdaLabel(lambda: KtLambdaExpression): String? {
        (lambda.parent as? KtLabeledExpression)?.getLabelName()?.let { return it }
        val call = enclosingLambdaCall(lambda)
        return (call?.calleeExpression as? KtNameReferenceExpression)?.getReferencedName()
    }
}

/** Second pass over every Kotlin file: resolves references and declaration relations. */
internal class ReferencePass(
    private val walker: FileWalker,
    private val symbolResolver: SymbolResolver,
    private val frameBuilder: FrameBuilder,
    private val directives: DirectiveReader,
    callClassifier: SemanticCallClassifier,
) {
    private val sourceIndex = walker.sourceIndex
    private val argumentFlow = ArgumentFlow(symbolResolver)
    private val callArguments = CallArguments(sourceIndex, walker.decls, walker.keyByPsi)
    private val codeReader = CodeReader(symbolResolver, sourceIndex)
    private val externalCalls = ExternalCallHelper(walker, symbolResolver, frameBuilder, callClassifier, argumentFlow)

    fun references(session: KaSession, file: KtFile, stringNames: MutableSet<String>) {
        with(session) {
            val unitId = requireNotNull(sourceIndex.unitOf(file)) { "unknown file: ${file.virtualFile.path}" }
            val unit = walker.unitById.getValue(unitId)
            val scope = FileScope(unit, walker.fileFacts.getValue(sourceIndex.relPath(file)).isGenerated)
            val directCalls = IdentityHashMap<KtCallExpression, Boolean>() // determinism: lookup only
            file.accept(
                object : PsiRecursiveElementWalkingVisitor() {
                    override fun visitElement(element: PsiElement) {
                        if (element is KtElement && !unit.isTest) {
                            walker.valueUses.visit(session, element, symbolResolver, unitId)
                        }

                        when (element) {
                            is KDoc, is KtPackageDirective -> return

                            is KtImportDirective -> {
                                element.importedReference?.let { imported ->
                                    val name = (imported as? KtQualifiedExpression)?.selectorExpression ?: imported
                                    (name as? KtSimpleNameExpression)?.let {
                                        reference(it, scope, RefKind.IMPORT, directCalls)
                                    }
                                }
                                return
                            }

                            is KtAnnotationEntry -> if (element.parent !is KtFileAnnotationList) {
                                directives.recordSuppression(session, element, "declaration")
                            }

                            is KtStringTemplateExpression -> recordStringNames(element, stringNames)

                            // Resolved in elementFinished when callee found no direct function (implicit invoke).
                            is KtCallExpression -> {}

                            is KtElement -> if (isReferenceable(element)) {
                                reference(element, scope, null, directCalls)
                            }
                        }

                        super.visitElement(element)
                    }

                    override fun elementFinished(element: PsiElement) {
                        if (element is KtCallExpression && element !in directCalls) {
                            reference(element, scope, null, directCalls)
                        }
                    }
                },
            )
            // Overrides and supertypes need every key, so they are resolved in this pass.
            for ([element, key] in walker.declsByFile[file].orEmpty()) {
                relations(element, key)
            }
        }
    }

    private fun KaSession.relations(element: KtDeclaration, key: String) {
        val decl = walker.decls[key] ?: return
        // A constructor property overrides through its generated property, not its parameter.
        val symbol =
            (element as? KtParameter)?.let { (it.symbol as? KaValueParameterSymbol)?.primaryConstructorProperty }
                ?: element.symbol
        val overrides = (symbol as? KaCallableSymbol)?.directlyOverriddenSymbols
            ?.mapNotNull { symbolResolver.targetOf(this, it)?.key }
            ?.toSortedSet()
            .orEmpty()
        val supertypes = supertypesOf(symbol)
        val delegate = (element as? KtProperty)?.delegateExpression
            ?.let { delegateHead(it) }
            ?.let { symbolResolver.calleeKey(this, it) }
        val paramInvokeFrames = if (walker.unitById[decl.unit]?.isTest == true) {
            emptyMap()
        } else {
            ParamInvokeTracker.collect(this, element, decl, frameBuilder, sourceIndex)
        }
        val code = (element as? KtNamedFunction)
            ?.takeIf { walker.unitById[decl.unit]?.isTest != true }
            ?.takeIf { walker.fileFacts[decl.pos.file]?.isGenerated != true }
            ?.let { codeReader.read(this, it, key) }
        val hasRelations = overrides.isNotEmpty() || supertypes.isNotEmpty() || delegate != null
        if (hasRelations || paramInvokeFrames.isNotEmpty() || code != null) {
            walker.decls[key] = decl.copy(
                overrides = overrides.toList(),
                supertypes = supertypes,
                delegate = delegate,
                paramInvokeFrames = paramInvokeFrames,
                code = code,
            )
        }
    }

    private fun KaSession.supertypesOf(symbol: KaSymbol): List<String> =
        (symbol as? KaClassSymbol)?.superTypes?.mapNotNull { type ->
            val classType = type as? KaClassType ?: return@mapNotNull null
            val target = symbolResolver.targetOf(this, classType.symbol)?.key ?: return@mapNotNull null
            if (target == "${EXT_PREFIX}kotlin.Any") {
                return@mapNotNull null
            }

            val args = classType.typeArguments.joinToString(",") { projection(it) }
            if (args.isEmpty()) target else "$target<$args>"
        }?.toSortedSet()?.toList().orEmpty()

    private fun KaSession.projection(projection: KaTypeProjection): String = when (projection) {
        is KaTypeArgumentWithVariance -> renderType(projection.type)
        is KaStarTypeProjection -> "*"
    }

    private fun KaSession.reference(
        element: KtElement,
        scope: FileScope,
        forcedKind: RefKind?,
        directCalls: MutableMap<KtCallExpression, Boolean>,
    ) {
        val calleeOf = (element as? KtNameReferenceExpression)
            ?.let { it.parent as? KtCallExpression }
            ?.takeIf { it.calleeExpression == element }
        for (reference in element.references) {
            if (reference !is KtReference) {
                continue
            }

            // Analysis API can throw IllegalStateException on unsupported or synthetic PSI references; skip them.
            val symbols = try {
                reference.resolveToSymbols()
            } catch (_: IllegalStateException) {
                continue
            }

            if (calleeOf != null && symbols.any { it is KaFunctionSymbol && it !is KaPropertyAccessorSymbol }) {
                directCalls[calleeOf] = true
            }

            for (symbol in symbols) {
                recordReference(element, reference, symbol, scope, forcedKind)
            }
        }
    }

    private fun KaSession.recordReference(
        element: KtElement,
        reference: KtReference,
        symbol: KaSymbol,
        scope: FileScope,
        forcedKind: RefKind?,
    ) {
        // `=`, `+=` and `++` on a property resolve to its setter: the WRITE on its name says it all.
        if (isAccessorSymbol(symbol) && isAssignmentOperator(element)) {
            return
        }

        val [target, viaGenerated] = symbolResolver.targetOf(this, symbol) ?: return
        val kind = forcedKind ?: kindOf(element, reference)
        val external = target.startsWith(EXT_PREFIX)
        if (external && kind != RefKind.CALL) {
            recordSyntheticIfApplicable(element, symbol, scope, viaGenerated, kind)
            return
        }

        val from = if (kind == RefKind.IMPORT) null else enclosingKey(element)
        val call = callForCallee(element)
        val resolvedCall =
            externalCalls.resolveFunctionCall(this, kind, external || scope.unit.isTest, element, call)
        val flags = referenceFlags(element, scope, viaGenerated, kind, call)
        var boundMethodArgs: List<BoundMethodArg> = emptyList()
        val args = when {
            kind != RefKind.CALL -> emptyList()

            external -> {
                externalCalls.classify(this, symbol, hasValueArgs(call), resolvedCall, flags)
                emptyList()
            }

            else -> {
                boundMethodArgs = extractBoundMethodArgs(this, element, symbol, walker.decls[target])
                callArguments.arguments(this, element, symbol, target, from)
            }
        }
        val frames = if (kind == RefKind.CALL) frameBuilder.frames(this, element) else emptyList()
        val (argOf, flowsInto) =
            argumentFlow.flowOf(this, element, kind, external, scope.unit.isTest && "wall-clock" in flags)
        val statement = removableStatement(element, kind)
        val inferredReturnType = externalCalls.inferredReturnType(this, scope.unit.isTest, call, resolvedCall)
        walker.refs += Ref(
            from,
            target,
            kind,
            sourceIndex.pos(element),
            flags.toList(),
            args,
            frames,
            argOf,
            flowsInto,
            statement,
            boundMethodArgs,
            inferredReturnType,
        )
    }

    private fun KaSession.recordSyntheticIfApplicable(
        element: KtElement,
        symbol: KaSymbol,
        scope: FileScope,
        viaGenerated: Boolean,
        kind: RefKind,
    ) {
        if (kind == RefKind.READ && symbol is KaSyntheticJavaPropertySymbol) {
            val flags = referenceFlags(element, scope, viaGenerated, RefKind.CALL, call = null)
            externalCalls.recordSyntheticJavaGetter(this, element, symbol, enclosingKey(element), flags)
        }
    }

    private fun removableStatement(element: KtElement, kind: RefKind): Pos? {
        if (kind != RefKind.WRITE) {
            return null
        }

        return (element as? KtSimpleNameExpression)?.let { removableWrite(it) }?.let { sourceIndex.pos(it) }
    }

    private fun KaSession.referenceFlags(
        element: KtElement,
        scope: FileScope,
        viaGenerated: Boolean,
        kind: RefKind,
        call: KtCallExpression?,
    ): TreeSet<String> {
        val flags = TreeSet<String>()
        if (scope.unit.isTest) {
            flags += "test"
        }

        if (scope.generatedFile || viaGenerated) {
            flags += "generated"
        }

        if (element.parent is KtValueArgumentName) {
            flags += "argument-name"
        }

        val name = element as? KtSimpleNameExpression
        val unary = name?.let { assignmentTarget(it).parent as? KtUnaryExpression }
        if (kind == RefKind.WRITE && unary != null && resultUsed(unary)) {
            flags += "value-used"
        }

        name?.let { flags += typeNameFlags(it, kind) }
        if (kind == RefKind.CALL && call != null && isPolling(call, scope)) {
            flags += "polling"
        }

        return flags
    }

    /** The non-local declaration that owns code at [element]: what keeps the code alive. */
    private fun enclosingKey(element: PsiElement): String? {
        var child: PsiElement = element
        var p: PsiElement? = element.parent
        while (p != null && p !is KtFile) {
            classConstructionOwner(p, child)?.let { return it }
            if (p is KtDeclaration && walker.keyByPsi.containsKey(p)) {
                return walker.keyByPsi[p]
            }

            child = p
            p = p.parent
        }

        return null
    }

    /** Code that runs as part of constructing the enclosing class (`init`, supertypes, property initializers). */
    private fun classConstructionOwner(element: PsiElement, child: PsiElement): String? {
        val ownedByClass = when (element) {
            is KtClassInitializer, is KtSuperTypeList, is KtPrimaryConstructor, is KtSecondaryConstructor -> true

            // Default values of constructor properties run when the class is constructed.
            is KtParameter -> child == element.defaultValue && walker.keyByPsi.containsKey(element)

            is KtProperty -> {
                val initOrDelegate = child == element.initializer || child == element.delegate
                walker.keyByPsi.containsKey(element) && element.parent is KtClassBody && initOrDelegate
            }

            else -> false
        }
        if (!ownedByClass) {
            return null
        }

        return element.getStrictParentOfType<KtClassOrObject>()?.let { walker.keyByPsi[it] }
    }
}

private fun isAccessorSymbol(symbol: KaSymbol): Boolean =
    symbol is KaVariableSymbol || symbol is KaPropertyAccessorSymbol

private fun recordStringNames(element: KtStringTemplateExpression, stringNames: MutableSet<String>) {
    val text = element.entries.joinToString("") { it.text }
    if (!element.hasInterpolation()) {
        if (DOTTED_NAME.matches(text)) {
            stringNames += text.replace('$', '.')
        } else {
            ExternalResourceScanner.scanTextForFqNames(text, stringNames)
        }
    }

    // Source code a test compiles (an annotation processor's test): what it imports.
    SOURCE_IMPORT.findAll(text).forEach { stringNames += it.groupValues[1] }
}

/** Non-KDoc PSI elements that can carry a [KtReference] (excluding `KtLabelReferenceExpression`, local jumps only). */
private fun isReferenceable(element: PsiElement): Boolean = when (element) {
    // `_` takes no component.
    is KtDestructuringDeclarationEntry -> element.name != "_"

    is KtNameReferenceExpression,
    is KtOperationReferenceExpression,
    is KtArrayAccessExpression,
    is KtValueArgument,
    is KtForExpression,
    is KtPropertyDelegate,
    is KtCollectionLiteralExpression,
    is KtConstructorDelegationReferenceExpression,
    is KtEnumEntrySuperclassReferenceExpression,
    -> true

    else -> false
}

/** The innermost call of `option("--x").int().default(1)` or `parser.option(...)`. */
private fun delegateHead(expression: KtExpression): KtCallExpression? {
    var current: KtExpression? = expression
    var head: KtCallExpression? = null
    while (current != null) {
        current = when (current) {
            is KtCallExpression -> {
                head = current
                null
            }

            is KtQualifiedExpression -> {
                (current.selectorExpression as? KtCallExpression)?.let { head = it }
                current.receiverExpression
            }

            else -> null
        }
    }

    return head
}

private fun kindOf(element: KtElement, reference: KtReference): RefKind {
    if (reference !is KtSimpleNameReference) {
        return if (element is KtPropertyDelegate || element.parent is KtPropertyDelegate) {
            RefKind.DELEGATE
        } else {
            RefKind.OPERATOR
        }
    }

    val name = element as? KtSimpleNameExpression ?: return RefKind.READ
    if (name is KtOperationReferenceExpression) {
        return RefKind.OPERATOR
    }

    return when (val parent = name.parent) {
        is KtUserType -> userTypeKind(parent)

        is KtCallableReferenceExpression ->
            if (parent.callableReference == name) RefKind.CALLABLE_REF else RefKind.READ

        is KtCallExpression -> if (parent.calleeExpression == name) RefKind.CALL else RefKind.READ

        else -> if (isWrite(name)) RefKind.WRITE else RefKind.READ
    }
}

private fun userTypeKind(parent: KtUserType): RefKind {
    val typeRef = parent.getStrictParentOfType<KtTypeReference>()
    return when {
        typeRef?.parent is KtConstructorCalleeExpression &&
            typeRef.parent.parent is KtAnnotationEntry -> RefKind.ANNOTATION

        typeRef?.getStrictParentOfType<KtSuperTypeList>() != null &&
            typeRef.getStrictParentOfType<KtCallExpression>() == null -> RefKind.SUPERTYPE

        else -> RefKind.TYPE
    }
}

/** The walk up from a call stops at its declaration; a lambda is a declaration too, but not where it stops. */
private fun endsWalk(element: PsiElement): Boolean =
    element is KtFile || (element is KtDeclaration && element !is KtFunctionLiteral)

private fun callForCallee(element: KtElement): KtCallExpression? =
    (element.parent as? KtCallExpression)?.takeIf { it.calleeExpression == element }

private fun hasValueArgs(call: KtCallExpression?): Boolean = call != null && call.valueArguments.isNotEmpty()

/**
 * In a loop that waits for a condition: a `while`, a `for` that `break`s, a `repeat` that returns.
 * Lambdas in between do not matter: `while (!ready) withContext(IO) { sleep(5) }` still polls.
 */
private fun isPolling(call: KtCallExpression, scope: FileScope): Boolean {
    var p = call.parent
    while (p != null && !endsWalk(p)) {
        val loopBody = when (p) {
            is KtWhileExpressionBase -> p.body
            is KtForExpression -> p.body.takeIf { scope.breaksOut(p) || scope.returnsOut(p) }
            else -> null
        }
        if (loopBody != null && PsiTreeUtil.isAncestor(loopBody, call, false)) {
            return true
        }

        if (p is KtFunctionLiteral && scope.returnsOut(p)) {
            return true
        }

        p = p.parent
    }

    return false
}

/** Resolves dispatch receivers, test inferred generic return types, and synthetic Java property getters. */
private class ExternalCallHelper(
    private val walker: FileWalker,
    private val symbolResolver: SymbolResolver,
    private val frameBuilder: FrameBuilder,
    private val callClassifier: SemanticCallClassifier,
    private val argumentFlow: ArgumentFlow,
) {
    fun resolveFunctionCall(
        session: KaSession,
        kind: RefKind,
        needed: Boolean,
        element: KtElement,
        call: KtCallExpression?,
    ): KaFunctionCall<*>? {
        if (!needed || kind != RefKind.CALL) {
            return null
        }

        val targetCall = call ?: element as? KtCallExpression ?: return null
        return with(session) { targetCall.resolveToCall()?.successfulFunctionCallOrNull() }
    }

    fun classify(
        session: KaSession,
        symbol: KaSymbol,
        hasArgs: Boolean,
        resolvedCall: KaFunctionCall<*>?,
        flags: MutableSet<String>,
    ) {
        val recvClassId = dispatchReceiverClassId(session, resolvedCall)
        callClassifier.classifyExternalCall(session, symbol, hasArgs, flags, recvClassId)
    }

    fun dispatchReceiverClassId(session: KaSession, call: KaSimpleCall<*, *>?): ClassId? = with(session) {
        val type = call?.dispatchReceiver?.type?.fullyExpandedType?.lowerBoundIfFlexible() ?: return null
        (type as? KaClassType)?.symbol?.classId
    }

    fun inferredReturnType(
        session: KaSession,
        isTest: Boolean,
        call: KtCallExpression?,
        resolved: KaFunctionCall<*>?,
    ): String? {
        if (!isTest || call == null || resolved == null) {
            return null
        }

        return with(session) {
            if (resolved.symbol.returnType.lowerBoundIfFlexible() !is KaTypeParameterType) {
                return null
            }

            val substituted = resolved.signature.returnType.fullyExpandedType.lowerBoundIfFlexible() as? KaClassType
                ?: return null
            val key = symbolResolver.targetOf(this, substituted.symbol)?.key ?: return null
            key.takeUnless { it.startsWith(EXT_PREFIX) }
        }
    }

    fun recordSyntheticJavaGetter(
        session: KaSession,
        element: KtElement,
        symbol: KaSyntheticJavaPropertySymbol,
        from: String?,
        flags: TreeSet<String>,
    ) {
        with(session) {
            val getter = symbol.javaGetterSymbol
            val getterTarget = symbolResolver.targetOf(this, getter)?.key ?: return
            val varCall = element.resolveToCall()?.successfulVariableAccessCall()
            val recvClassId = dispatchReceiverClassId(this, varCall)
            callClassifier.classifyExternalCall(
                this,
                getter,
                hasArgs = false,
                flags = flags,
                dispatchReceiverClassId = recvClassId,
            )
            if ("blocking" !in flags && "sleep" !in flags && "wall-clock" !in flags) {
                return
            }

            val frames = frameBuilder.frames(this, element)
            val trackClockFlow = "test" in flags && "wall-clock" in flags
            val flowsInto = argumentFlow.flowOf(this, element, RefKind.CALL, external = true, trackClockFlow).flowsInto
            walker.refs += Ref(
                from = from,
                to = getterTarget,
                kind = RefKind.CALL,
                pos = walker.sourceIndex.pos(element),
                flags = flags.toList(),
                frames = frames,
                flowsInto = flowsInto,
            )
        }
    }
}

/** Collects enclosing [Frame] chains for non-escaping functional parameters of non-open project functions. */
private object ParamInvokeTracker {
    fun collect(
        session: KaSession,
        element: KtDeclaration,
        decl: Decl,
        frameBuilder: FrameBuilder,
        sourceIndex: SourceIndex,
    ): Map<Int, List<List<Frame>>> {
        if (element !is KtNamedFunction || !isEligible(decl)) {
            return emptyMap()
        }

        val body = element.bodyExpression ?: return emptyMap()
        val paramIndexByPsi = functionalParamIndices(element, decl)
        if (paramIndexByPsi.isEmpty()) {
            return emptyMap()
        }

        val paramNames = decl.params.filterTo(ArrayList()) { it.isFunctional }.mapTo(TreeSet()) { it.name }
        val visitor = ParamInvokeVisitor(session, paramIndexByPsi, paramNames, frameBuilder, sourceIndex)
        body.accept(visitor)
        val result = TreeMap<Int, List<List<Frame>>>()
        for ([index, calls] in visitor.invocations) {
            if (index !in visitor.escaped && calls.isNotEmpty() && calls.none { it.second.isEmpty() }) {
                result[index] = calls.sortedBy { it.first }.map { it.second }
            }
        }

        return result
    }

    private fun isEligible(decl: Decl): Boolean = decl.kind == DeclKind.FUN &&
        decl.modality != "abstract" &&
        "abstract" !in decl.flags &&
        "open" !in decl.flags &&
        decl.params.any { it.isFunctional }

    private fun functionalParamIndices(function: KtNamedFunction, decl: Decl): Map<PsiElement, Int> {
        val byPsi = IdentityHashMap<PsiElement, Int>() // determinism: lookup only
        val psiParams = function.valueParameters
        for (index in decl.params.indices) {
            if (decl.params[index].isFunctional && index < psiParams.size) {
                byPsi[psiParams[index]] = index
            }
        }

        return byPsi
    }

    fun resolvedParamIndex(
        session: KaSession,
        name: KtNameReferenceExpression,
        paramIndexByPsi: Map<PsiElement, Int>,
    ): Int? = with(session) {
        val symbols = try {
            name.mainReference.resolveToSymbols()
        } catch (_: IllegalStateException) {
            return null
        }
        for (symbol in symbols) {
            if (symbol is KaValueParameterSymbol) {
                val index = symbol.psi?.let { paramIndexByPsi[it] }
                if (index != null) {
                    return index
                }
            }
        }

        null
    }

    fun directInvokeCall(session: KaSession, name: KtNameReferenceExpression): KtCallExpression? = with(session) {
        val bare = outermostParenthesized(name)
        val parent = bare.parent
        if (parent is KtCallExpression && parent.calleeExpression == bare) {
            return parent
        }

        if (parent is KtQualifiedExpression && parent.receiverExpression == bare) {
            val selector = parent.selectorExpression as? KtCallExpression ?: return null
            val calleeName = (selector.calleeExpression as? KtNameReferenceExpression)?.getReferencedName()
            if (calleeName == "invoke" && selector.resolveToCall()?.successfulFunctionCallOrNull() != null) {
                return selector
            }
        }

        null
    }
}

private class ParamInvokeVisitor(
    private val session: KaSession,
    private val paramIndexByPsi: Map<PsiElement, Int>,
    private val paramNames: Set<String>,
    private val frameBuilder: FrameBuilder,
    private val sourceIndex: SourceIndex,
) : PsiRecursiveElementWalkingVisitor() {
    val invocations = TreeMap<Int, ArrayList<Pair<Pos, List<Frame>>>>()
    val escaped = TreeSet<Int>()

    override fun visitElement(node: PsiElement) {
        if (node is KDoc) {
            return
        }

        if (node is KtNameReferenceExpression) {
            recordName(node)
        }

        super.visitElement(node)
    }

    private fun recordName(node: KtNameReferenceExpression) {
        val isSelector = (node.parent as? KtQualifiedExpression)?.selectorExpression == node
        if (node.getReferencedName() !in paramNames || isSelector) {
            return
        }

        val paramIndex = ParamInvokeTracker.resolvedParamIndex(session, node, paramIndexByPsi) ?: return
        if (paramIndex in escaped) {
            return
        }

        val callExpr = ParamInvokeTracker.directInvokeCall(session, node)
        if (callExpr == null) {
            escaped += paramIndex
            return
        }

        invocations.getOrPut(paramIndex) { ArrayList() } +=
            sourceIndex.pos(callExpr) to frameBuilder.frames(session, callExpr)
    }
}

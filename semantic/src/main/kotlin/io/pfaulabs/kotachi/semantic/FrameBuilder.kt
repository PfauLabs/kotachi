package io.pfaulabs.kotachi.semantic

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.resolution.KaFunctionCall
import org.jetbrains.kotlin.analysis.api.resolution.KaImplicitReceiverValue
import org.jetbrains.kotlin.analysis.api.resolution.successfulFunctionCallOrNull
import org.jetbrains.kotlin.analysis.api.resolution.symbol
import org.jetbrains.kotlin.analysis.api.symbols.KaAnonymousFunctionSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaConstructorSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaFunctionSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaNamedFunctionSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaReceiverParameterSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaValueParameterSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaVariableSymbol
import org.jetbrains.kotlin.analysis.api.types.KaFunctionType
import org.jetbrains.kotlin.idea.references.mainReference
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtCallElement
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtFunctionLiteral
import org.jetbrains.kotlin.psi.KtLabeledExpression
import org.jetbrains.kotlin.psi.KtLambdaArgument
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtValueArgument
import org.jetbrains.kotlin.psi.KtValueArgumentList
import java.util.IdentityHashMap

/** Array classes whose constructor runs its initializer lambda in place. */
private val ARRAY_CLASSES = setOf(
    "kotlin.Array", "kotlin.BooleanArray", "kotlin.ByteArray", "kotlin.CharArray", "kotlin.ShortArray",
    "kotlin.IntArray", "kotlin.LongArray", "kotlin.FloatArray", "kotlin.DoubleArray",
)

/** Builds enclosing lambda/local/object [Frame] chains for call references. */
internal class FrameBuilder(
    private val sourceIndex: SourceIndex,
    private val symbolResolver: SymbolResolver,
    private val keyByPsi: Map<PsiElement, String>,
) {
    private val dispatchers = DispatcherResolver(symbolResolver)
    private val frameCache = IdentityHashMap<PsiElement, Frame>() // determinism: lookup only

    fun frames(session: KaSession, element: PsiElement): List<Frame> = with(session) {
        val frames = ArrayList<Frame>()
        var p = element.parent
        while (p != null && p !is KtFile) {
            if (p is KtDeclaration && keyByPsi.containsKey(p)) {
                break
            }

            when (p) {
                is KtLambdaExpression -> frames += frameCache.getOrPut(p) { lambdaFrame(p) }

                is KtNamedFunction ->
                    if (p.name == null) {
                        frames += frameCache.getOrPut(p) { lambdaFrame(p) }
                    } else {
                        val suspend = p.hasModifier(KtTokens.SUSPEND_KEYWORD)
                        frames += Frame("local-fun", suspend = suspend, pos = sourceIndex.pos(p))
                    }

                is KtClassOrObject -> frames += Frame("object", pos = sourceIndex.pos(p))
            }

            p = p.parent
        }

        frames
    }

    private fun KaSession.lambdaFrame(function: KtExpression): Frame {
        val framePos = sourceIndex.pos(function)
        val suspend = (function.expressionType as? KaFunctionType)?.isSuspend == true
        val call = enclosingLambdaCall(function) ?: return Frame("lambda", suspend = suspend, pos = framePos)
        val resolved = call.resolveToCall()?.successfulFunctionCallOrNull()
        val callee = resolved?.symbol
        val calleeId = callee?.let { symbolResolver.targetOf(this, it)?.key }
        // An inline function runs the lambda in place, unless the parameter opts out; so do the array
        // constructors that take an initializer (`LongArray(n) { … }`).
        val parameter = lambdaParameter(resolved, function)
        val inlineCallee = (callee as? KaNamedFunctionSymbol)?.isInline == true ||
            (callee as? KaConstructorSymbol)?.containingClassId?.asFqNameString() in ARRAY_CLASSES
        val inline = inlineCallee && parameter != null && !parameter.isNoinline
        if (inline) {
            return Frame(kind = "lambda", callee = calleeId, suspend = suspend, inline = true, pos = framePos)
        }

        val dispatcher = callDispatcher(call)
        val inheritsContext = dispatcher == null && suspend && inheritsEnclosingContext(call, resolved, callee)
        return Frame(
            kind = "lambda",
            callee = calleeId,
            calleeArgs = calleeArguments(call),
            dispatcher = dispatcher,
            suspend = suspend,
            inline = false,
            inheritsContext = inheritsContext,
            paramIndex = parameterIndex(callee, parameter),
            chained = (call as? KtCallExpression)?.let { chainedCalls(it) }.orEmpty(),
            pos = framePos,
        )
    }

    private fun KaSession.inheritsEnclosingContext(
        call: KtCallElement,
        resolved: KaFunctionCall<*>?,
        callee: KaFunctionSymbol?,
    ): Boolean {
        if ((callee as? KaNamedFunctionSymbol)?.isSuspend == true) {
            return true
        }

        if (resolved == null) {
            return false
        }

        val enclosingLambda = enclosingLambdaReceiver(resolved, call) ?: return false
        val outerFrame = frameCache.getOrPut(enclosingLambda) { lambdaFrame(enclosingLambda) }
        return outerFrame.suspend && !outerFrame.inline
    }

    private fun KaSession.enclosingLambdaReceiver(resolved: KaFunctionCall<*>, call: KtCallElement): KtExpression? {
        for (receiver in listOfNotNull(resolved.extensionReceiver, resolved.dispatchReceiver)) {
            val implicit = receiver as? KaImplicitReceiverValue ?: continue
            val anon = when (val sym = implicit.symbol) {
                is KaAnonymousFunctionSymbol -> sym
                is KaReceiverParameterSymbol -> sym.owningCallableSymbol as? KaAnonymousFunctionSymbol
                else -> null
            } ?: continue
            val expr = lambdaExpressionOf(anon)
            if (expr != null && PsiTreeUtil.isAncestor(expr, call, true)) {
                return expr
            }
        }

        return null
    }

    /**
     * Every name in the call's non-lambda arguments (`launch(dispatcher)`,
     * `withContext(NonCancellable + Dispatchers.IO)`); a parameter or local has no id, so it is given by name.
     */
    private fun KaSession.calleeArguments(call: KtCallElement): List<String> = call.valueArguments.flatMap { arg ->
        val expression = arg.getArgumentExpression()
        if (expression == null || expression is KtLambdaExpression) {
            return@flatMap emptyList()
        }

        val names = PsiTreeUtil.collectElementsOfType(expression, KtNameReferenceExpression::class.java)
        names.mapNotNull { name ->
            val symbol = name.mainReference.resolveToSymbol()
            symbol?.let { symbolResolver.targetOf(this, it)?.key }
                ?: (symbol as? KaVariableSymbol)?.let { "local|${name.getReferencedName()}" }
        }
    }.distinct().sorted()

    /** The dispatcher [call]'s callee, arguments, or `CoroutineScope` receiver select; explicit arguments win. */
    private fun KaSession.callDispatcher(call: KtCallElement): String? {
        val arguments =
            call.valueArguments.mapNotNull { it.getArgumentExpression() }.filter { it !is KtLambdaExpression }
        val explicit = (listOfNotNull(call.calleeExpression) + arguments)
            .mapNotNull { dispatchers.dispatcherOf(this, it) }
            .lastOrNull()
        if (explicit != null) {
            return explicit
        }

        val qualified = (call.parent as? KtQualifiedExpression)?.takeIf { it.selectorExpression == call }
        return qualified?.let { dispatchers.scopeDispatcherOf(this, it.receiverExpression) }
    }

    /** Calls applied to [call]'s result, as in `flow { ... }.flowOn(Dispatchers.IO)`. */
    private fun KaSession.chainedCalls(call: KtCallExpression): List<String> {
        val chained = ArrayList<String>()
        var current: KtExpression = call
        (current.parent as? KtQualifiedExpression)?.takeIf { it.selectorExpression == current }?.let {
            current = it
        }
        while (true) {
            val outer = current.parent as? KtDotQualifiedExpression ?: break
            if (outer.receiverExpression != current) {
                break
            }

            val selector = outer.selectorExpression as? KtCallExpression ?: break
            recordChainedSelector(selector, chained)
            current = outer
        }

        return chained
    }

    private fun KaSession.recordChainedSelector(selector: KtCallExpression, chained: MutableList<String>) {
        val callee = selector.resolveToCall()?.successfulFunctionCallOrNull()?.symbol
        callee?.let { symbolResolver.targetOf(this, it)?.key }?.let { chained += it }
        for (valueArg in selector.valueArguments) {
            val arg = valueArg.getArgumentExpression() ?: continue
            val dispatcher = dispatchers.dispatcherOf(this, arg)
            if (dispatcher != null) {
                chained += "arg:$dispatcher"
                continue
            }

            val name = (arg as? KtDotQualifiedExpression)?.selectorExpression as? KtNameReferenceExpression
                ?: arg as? KtNameReferenceExpression
            val symbol = name?.mainReference?.resolveToSymbol() ?: continue
            symbolResolver.targetOf(this, symbol)?.key?.let { chained += "arg:$it" }
        }
    }
}

internal fun enclosingLambdaCall(function: KtExpression): KtCallElement? {
    var argument: PsiElement? = outermostParenthesized(function).parent
    if (argument is KtLabeledExpression) {
        argument = argument.parent
    }

    return when (argument) {
        is KtLambdaArgument -> argument.parent as? KtCallElement
        is KtValueArgument -> (argument.parent as? KtValueArgumentList)?.parent as? KtCallElement
        else -> null
    }
}

private fun lambdaParameter(resolved: KaFunctionCall<*>?, function: KtExpression): KaValueParameterSymbol? {
    val mapping = resolved?.valueArgumentMapping ?: return null
    mapping[function]?.symbol?.let { return it }
    val wrapped = outermostParenthesized(function)
    mapping[wrapped]?.symbol?.let { return it }
    val labeled = wrapped.parent as? KtLabeledExpression ?: return null
    return mapping[labeled]?.symbol
}

private fun parameterIndex(callee: KaFunctionSymbol?, parameter: KaValueParameterSymbol?): Int? {
    if (callee == null || parameter == null) {
        return null
    }

    return callee.valueParameters.indexOfFirst { it.name == parameter.name }.takeIf { it >= 0 }
}

private fun lambdaExpressionOf(anon: KaAnonymousFunctionSymbol): KtExpression? = when (val psi = anon.psi) {
    is KtFunctionLiteral -> psi.parent as? KtLambdaExpression
    is KtNamedFunction -> psi.takeIf { it.name == null }
    else -> null
}

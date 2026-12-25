package io.pfaulabs.kotachi.semantic

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.renderer.types.KaExpandedTypeRenderingMode
import org.jetbrains.kotlin.analysis.api.renderer.types.impl.KaTypeRendererForSource
import org.jetbrains.kotlin.analysis.api.resolution.successfulFunctionCallOrNull
import org.jetbrains.kotlin.analysis.api.resolution.symbol
import org.jetbrains.kotlin.analysis.api.symbols.KaClassLikeSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaClassSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaConstructorSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaFunctionSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaJavaFieldSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaKotlinPropertySymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaNamedFunctionSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaSymbolModality
import org.jetbrains.kotlin.analysis.api.symbols.KaValueParameterSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaVariableSymbol
import org.jetbrains.kotlin.analysis.api.types.KaClassType
import org.jetbrains.kotlin.analysis.api.types.KaType
import org.jetbrains.kotlin.idea.references.KtReference
import org.jetbrains.kotlin.idea.references.mainReference
import org.jetbrains.kotlin.psi.KtAnnotatedExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtCallableReferenceExpression
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtLabeledExpression
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtParenthesizedExpression
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtSimpleNameExpression
import org.jetbrains.kotlin.psi.KtTypeParameterListOwner
import org.jetbrains.kotlin.psi.KtValueArgument
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType
import org.jetbrains.kotlin.types.Variance
import java.util.IdentityHashMap
import java.util.TreeMap
import java.util.TreeSet

/** Annotations of types, the marks of Java types, and the packages of anonymous objects: they tell no code apart. */
private val TYPE_MARKS = Regex("""@(?![\w.]*\bComposable\b)[\w.]+(\([^)]*\))? |!|[\w.]+(?=\.`<anonymous>`)""")

private val EXPANDED = KaTypeRendererForSource.WITH_QUALIFIED_NAMES.with {
    expandedTypeRenderingMode = KaExpandedTypeRenderingMode.RENDER_EXPANDED_TYPE
}

/** `name` in `(name: kotlin.String) -> kotlin.Unit`, which is the same type by any name. */
private val PARAMETER_NAMES = Regex("""(?<=[(]|, )\w+: """)

/** Of the fields of a node, where its end is. */
private const val END = 3

/** A local that a node declares or uses, with the type it has there. */
internal class CodeLocal(val number: Int, val type: KaType?)

/** Collects the [Code] of [owner], a function, a property or an `init`, from the nodes that are added. */
internal class CodeBuilder(private val session: KaSession, val owner: KtDeclaration) {
    private val labels = Interned()
    private val types = Interned()
    private val localNames = ArrayList<String>()
    private val nodes = ArrayList<Int>()

    /** The locals by what declares them; the `this` of a lambda or an extension function by the function. */
    private val locals = IdentityHashMap<PsiElement, Int>() // determinism: lookup only
    private val receivers = IdentityHashMap<PsiElement, Int>() // determinism: lookup only
    private val typeParameters = (owner as? KtTypeParameterListOwner)?.typeParameters.orEmpty().mapNotNull { it.name }

    /** Those of the classes around, with the types they have to be: `T` of two classes may be different things. */
    private val classTypeParameters: List<Pair<String, String>> = with(session) {
        generateSequence(owner.getStrictParentOfType<KtClassOrObject>()) { it.getStrictParentOfType() }
            .mapNotNull { it.symbol as? KaClassSymbol }.flatMap { it.typeParameters }
            .map { it.name.asString() to boundsOf(it) }
            .filter { [_, bounds] -> bounds.isNotEmpty() }
            .map { [name, bounds] -> name to "$name:$bounds" }.toList()
    }
    private val start = owner.textRange.startOffset

    fun build(pos: Pos): Code = Code(labels.all, types.all, localNames, nodes, owner.text, pos.line, pos.col)

    fun node(kind: CodeKind, label: String, at: PsiElement, type: KaType? = null, children: () -> Unit = {}) =
        local(kind, label, at, CodeLocal(-1, type), children)

    fun local(kind: CodeKind, label: String, at: PsiElement, local: CodeLocal, children: () -> Unit = {}) {
        val first = nodes.size
        nodes += labels.of(if (label.isEmpty()) kind.id else "${kind.id} $label")
        nodes += local.type?.let { types.of(shown(it)) } ?: -1
        nodes += local.number
        nodes += 0
        nodes += at.textRange.startOffset - start
        nodes += at.textRange.endOffset - start
        children()
        nodes[first + END] = nodes.size / Code.NODE_FIELDS
    }

    /** A new local that [owner] declares, or brings as its `this`. */
    fun declare(owner: PsiElement, name: String, isReceiver: Boolean = false): Int {
        localNames += name
        val number = localNames.size - 1
        (if (isReceiver) receivers else locals)[owner] = number
        return number
    }

    fun localOf(owner: PsiElement): Int? = locals[owner]

    fun receiverOf(owner: PsiElement): Int? = receivers[owner]

    /** The type with the function's own type parameters by their position, and those of the class with their bounds. */
    fun normalized(type: String): String {
        val own = typeParameters.mapIndexed { index, name -> name to "$$index" }
        return (own + classTypeParameters).fold(type.replace(TYPE_MARKS, "").replace(PARAMETER_NAMES, "")) {
                text,
                [name, shown],
            ->
            text.replace(Regex("(?<![\\w.])${Regex.escape(name)}(?![\\w.:])")) { shown }
        }
    }

    /** What the type is, whatever alias the code has for it: `IllegalArgumentException` is one of Java's. */
    fun shown(type: KaType): String = normalized(with(session) { type.render(EXPANDED, Variance.INVARIANT) })

    fun typeOf(element: PsiElement): KaType? = (element as? KtExpression)?.let { with(session) { it.expressionType } }
}

/** Texts by number, in the order they came. */
private class Interned {
    private val numbers = TreeMap<String, Int>()
    val all = ArrayList<String>()

    fun of(text: String): Int = numbers.getOrPut(text) {
        all += text
        all.size - 1
    }
}

/** What the names in the code of a function stand for; [self] is the key of the function. */
internal class CodeNames(
    private val session: KaSession,
    private val symbolResolver: SymbolResolver,
    private val self: String,
) {
    /** The key, or `self` for a recursive call: copies call themselves. */
    fun keyOf(symbol: KaSymbol): String? {
        val [target, isGenerated] = symbolResolver.targetOf(session, symbol) ?: return null
        return when {
            target == self -> "self"

            // `copy` and `toString` of a data class have its key.
            isGenerated && symbol is KaNamedFunctionSymbol -> "$target.${symbol.name.asString()}"

            target.startsWith(EXT_PREFIX) -> target + signatureOf(symbol)

            else -> target
        }
    }

    /** `(kotlin.Int)` for a function or a constructor. */
    private fun signatureOf(symbol: KaSymbol): String =
        (symbol as? KaFunctionSymbol)?.let { with(session) { signatureOf(it) } }.orEmpty()

    /** Which constructor of [created] is called, when it has several. */
    fun constructorOf(constructor: KaSymbol, created: KaSymbol): String {
        val isOneOfMany = with(session) {
            (created as? KaClassSymbol)?.declaredMemberScope?.constructors?.drop(1)?.any() == true
        }
        return if (isOneOfMany) signatureOf(constructor) else ""
    }

    fun symbolOf(element: KtElement): KaSymbol? = with(session) {
        // The Analysis API throws on some synthetic references.
        try {
            (element as? KtSimpleNameExpression)?.mainReference?.resolveToSymbol()
        } catch (_: IllegalStateException) {
            null
        }
    }

    /** The keys of what an operator, a `for` or a destructured name calls: `a[i] += 1` gets, adds and sets. */
    fun targetOf(element: PsiElement): String? = with(session) {
        element.references.filterIsInstance<KtReference>().flatMapTo(TreeSet()) { reference ->
            try {
                reference.resolveToSymbols().filterIsInstance<KaNamedFunctionSymbol>().mapNotNull { keyOf(it) }
            } catch (_: IllegalStateException) {
                emptyList()
            }
        }.joinToString(" ").ifEmpty { null }
    }

    /** The class itself, also when a type alias names it. */
    fun classOf(symbol: KaConstructorSymbol): KaSymbol =
        with(session) { (symbol.returnType.fullyExpandedType as? KaClassType)?.symbol } ?: symbol

    /** What declares a local: the parameter or the variable, or the lambda for an implicit `it`. */
    fun ownerOf(symbol: KaSymbol): PsiElement? {
        val isImplicit = symbol is KaValueParameterSymbol && symbol.isImplicitLambdaParameter
        return if (isImplicit) with(session) { symbol.containingDeclaration }?.psi else symbol.psi
    }

    /** Whether the code names a class or an object, and no value. */
    fun isClass(element: KtExpression): Boolean {
        val name = (element as? KtQualifiedExpression)?.selectorExpression ?: element
        return symbolOf(name) is KaClassLikeSymbol
    }

    /** The class of the function that is read, for a `::name` of one of its members without a receiver. */
    fun ownerOfReference(name: KtSimpleNameExpression, symbol: KaSymbol?): String? = with(session) {
        val reference = name.parent as? KtCallableReferenceExpression
        val isMember = (symbol as? KaNamedFunctionSymbol)?.containingDeclaration is KaClassSymbol
        val owner = name.getStrictParentOfType<KtClassOrObject>()?.symbol
        if (reference != null && reference.receiverExpression == null && isMember) owner?.let { keyOf(it) } else null
    }

    fun kindOf(symbol: KaVariableSymbol): CodeKind = when {
        symbol is KaKotlinPropertySymbol && symbol.isConst -> CodeKind.CONSTANT
        isStable(symbol) -> CodeKind.GET
        else -> CodeKind.READ
    }

    private fun isStable(symbol: KaVariableSymbol): Boolean {
        val hasField = symbol is KaKotlinPropertySymbol && !symbol.isDelegated &&
            symbol.ownModality == KaSymbolModality.FINAL && symbol.getter?.isNotDefault != true
        // Android's resource ids are not final in some builds, and still never change.
        val isResource =
            symbol is KaJavaFieldSymbol && symbol.callableId?.className?.pathSegments()?.first()?.asString() == "R"
        return (symbol.isVal && (hasField || symbol is KaJavaFieldSymbol)) || isResource
    }
}

/** `inline` when the function that takes the lambda runs it in place, `composable` when it composes it. */
internal fun KaSession.useOf(lambda: KtLambdaExpression): String {
    val argument = generateSequence(lambda.parent) { it.parent }
        .firstOrNull {
            it !is KtParenthesizedExpression && it !is KtLabeledExpression && it !is KtAnnotatedExpression
        }
    val element = (argument as? KtValueArgument)?.getStrictParentOfType<KtCallExpression>()
    val call = element?.resolveToCall()?.successfulFunctionCallOrNull()
    val parameter = call?.valueArgumentMapping?.entries
        ?.firstOrNull { [given, _] -> PsiTreeUtil.isAncestor(given, lambda, false) }?.value?.symbol
    val isInline = (call?.symbol as? KaNamedFunctionSymbol)?.isInline == true &&
        parameter?.isNoinline == false && !parameter.isCrossinline
    val isComposable = parameter?.returnType?.annotations
        ?.any { it.classId?.shortClassName?.asString() == "Composable" } == true
    return listOfNotNull("inline".takeIf { isInline }, "composable".takeIf { isComposable }).joinToString(" ")
}

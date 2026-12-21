package io.pfaulabs.kotachi.semantic

import com.intellij.psi.PsiElement
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.resolution.successfulFunctionCallOrNull
import org.jetbrains.kotlin.analysis.api.resolution.symbol
import org.jetbrains.kotlin.analysis.api.symbols.KaBackingFieldSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaCallableSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaClassLikeSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaConstructorSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaNamedFunctionSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaPropertyAccessorSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaSymbolOrigin
import org.jetbrains.kotlin.analysis.api.symbols.KaValueParameterSymbol
import org.jetbrains.kotlin.idea.references.mainReference
import org.jetbrains.kotlin.psi.KtCallElement
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtSimpleNameExpression

internal data class ResolvedTarget(val key: String, val generated: Boolean)

private data class ProjectKey(val key: String?, val generated: Boolean)

/** Resolves Kotlin Analysis API symbols and call expressions to fact keys. */
internal class SymbolResolver(
    private val sourceIndex: SourceIndex,
    private val keyOfPsi: (KaSession, PsiElement) -> String?,
) {
    fun calleeKey(session: KaSession, call: KtElement): String? {
        return with(session) {
            val symbol = when (call) {
                is KtCallElement -> call.resolveToCall()?.successfulFunctionCallOrNull()?.symbol
                is KtSimpleNameExpression -> call.mainReference.resolveToSymbol()
                else -> null
            } ?: return null

            targetOf(session, symbol)?.key
        }
    }

    /**
     * The fact id a resolved symbol stands for, and whether it was reached through a
     * plugin-generated member. Constructors stand for their class, accessors for their
     * property. Local declarations have no id.
     */
    fun targetOf(session: KaSession, raw: KaSymbol): ResolvedTarget? {
        return with(session) {
            val original = if (raw is KaCallableSymbol) raw.fakeOverrideOriginal else raw
            if (original is KaValueParameterSymbol) {
                val psi = original.psi as? KtParameter ?: return null
                return keyOfPsi(session, psi)?.let { ResolvedTarget(it, generated = false) }
            }

            generatedComponent(session, original)?.let { return ResolvedTarget(it, generated = false) }
            val symbol = unwrapMemberOwner(original) ?: return null
            val [projectKey, generated] = projectKeyOf(symbol)
            if (projectKey != null) {
                return ResolvedTarget(projectKey, generated)
            }

            val external = when (symbol) {
                is KaClassLikeSymbol -> symbol.classId?.asFqNameString()
                is KaCallableSymbol -> symbol.callableId?.asSingleFqName()?.asString()
                else -> null
            } ?: return null

            ResolvedTarget("$EXT_PREFIX$external", generated)
        }
    }

    /** The constructor property that a data class's generated `componentN()` returns. */
    private fun KaSession.generatedComponent(session: KaSession, symbol: KaSymbol): String? {
        if (symbol !is KaNamedFunctionSymbol || symbol.origin != KaSymbolOrigin.SOURCE_MEMBER_GENERATED) {
            return null
        }

        val index = COMPONENT_NAME.matchEntire(symbol.name.asString())?.groupValues?.get(1)?.toInt() ?: return null
        val owner = symbol.containingDeclaration?.psi as? KtClass ?: return null
        return owner.primaryConstructorParameters.getOrNull(index - 1)?.let { keyOfPsi(session, it) }
    }

    private fun KaSession.projectKeyOf(symbol: KaSymbol): ProjectKey {
        var generated = false
        var current: KaSymbol? = symbol
        while (current != null) {
            val psi = current.psi
            if (psi != null) {
                val file = psi.containingFile
                val key = if (file is KtFile && sourceIndex.contains(file)) keyOfPsi(this, psi) else null
                // `entries`, `values()` and `valueOf()` have the enum class itself for their source.
                val ofEnum = symbol is KaCallableSymbol && psi is KtClass
                return ProjectKey(key, generated || ofEnum)
            }

            val pluginOrigin =
                current.origin == KaSymbolOrigin.PLUGIN || current.origin == KaSymbolOrigin.SOURCE_MEMBER_GENERATED
            if (!pluginOrigin) {
                break
            }

            generated = true
            current = current.containingDeclaration
        }

        return ProjectKey(null, generated)
    }

    private fun KaSession.unwrapMemberOwner(symbol: KaSymbol): KaSymbol? = when (symbol) {
        is KaConstructorSymbol -> symbol.containingDeclaration
        is KaPropertyAccessorSymbol -> symbol.containingDeclaration
        is KaBackingFieldSymbol -> symbol.owningProperty
        else -> symbol
    }

    private companion object {
        val COMPONENT_NAME = Regex("component([1-9][0-9]*)")
    }
}

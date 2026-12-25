package io.pfaulabs.kotachi.rules

import io.pfaulabs.kotachi.semantic.Decl
import io.pfaulabs.kotachi.semantic.DeclKind
import io.pfaulabs.kotachi.semantic.Ref
import io.pfaulabs.kotachi.semantic.RefKind

/** References that construct a class where kotachi cannot see the arguments. */
private val CLASS_ESCAPES = setOf(RefKind.SUPERTYPE, RefKind.DELEGATE)
private val FIXED_SIGNATURE_FLAGS = setOf("open", "expect", "actual", "external", "operator", "main")

/** The calls to [decl], or null if it is also reached some way whose arguments kotachi does not see. */
internal fun Program.allCalls(decl: Decl): List<Ref>? {
    val refs = incoming[decl.key].orEmpty().filter { isUse(it) }
    val unseen = if (decl.kind == DeclKind.CLASS) {
        // A class handed to a call as a type may be built by reflection.
        handedToCallAsType(decl) || refs.any { it.kind in CLASS_ESCAPES }
    } else {
        // Passed around as a value, called from Java, or reached some way kotachi cannot see.
        refs.any { it.kind != RefKind.CALL }
    }

    return if (unseen) null else refs.filter { it.kind == RefKind.CALL }
}

/**
 * The parameters of production function or class [decl] are its own: no supertype, overrider, framework, Java caller
 * or user of a published API depends on them, so changing them takes only changing the calls in the program.
 */
internal fun Program.ownsSignature(decl: Decl): Boolean {
    if (!isProduction(decl) || isOutsideApi(decl) || !isSignatureOwn(decl)) {
        return false
    }

    // A framework may call or construct it, or fill its constructor properties.
    val properties = childDecls(decl.key).filter { it.isCtorProperty }
    if (hasFrameworkAnnotation(decl) || properties.any { hasFrameworkAnnotation(it) }) {
        return false
    }

    // Java code may call it with other arguments; kotachi does not resolve Java call sites.
    val unseenFromJava = decl.isPrivate || decl.name !in javaIdentifiersFor(decl.unit)
    return !isBytecodeReferenced(decl) && unseenFromJava
}

/** Not fixed by a supertype, nor open for overriders. */
private fun Program.isSignatureOwn(decl: Decl): Boolean {
    if (decl.isOverride || decl.isAbstract || decl.flags.any { it in FIXED_SIGNATURE_FLAGS }) {
        return false
    }

    return overriders[decl.key].orEmpty().isEmpty() && parentOf(decl)?.kind != DeclKind.INTERFACE
}

/** A function, or a class by its constructor; `copy()` passes other values to that of a data class. */
internal val Decl.isCallable: Boolean
    get() = kind == DeclKind.FUN || (kind == DeclKind.CLASS && modality == "final" && "data" !in flags)

package io.pfaulabs.kotachi.rules

import io.pfaulabs.kotachi.semantic.Decl
import io.pfaulabs.kotachi.semantic.DeclKind
import io.pfaulabs.kotachi.semantic.Ref
import io.pfaulabs.kotachi.semantic.RefKind

private val ABSTRACT = setOf("abstract", "sealed")

/**
 * A plugin's entry class, such as a `BurpExtension`: it extends a type of the program that loads the plugin, can be
 * created without arguments, and nothing in the program creates it.
 */
internal fun Program.isCreatedByHost(decl: Decl): Boolean {
    val creatable = (decl.kind == DeclKind.CLASS && decl.modality !in ABSTRACT) || decl.kind == DeclKind.OBJECT
    if (hostTypes.isEmpty() || !creatable || !isEffectivelyPublic(decl)) {
        return false
    }

    return decl.params.all { it.hasDefault } &&
        supertypeFqNames(decl).any { it in hostTypes } &&
        incoming[decl.key].orEmpty().none { isUseFromOutside(decl, it) }
}

private fun Program.isUseFromOutside(type: Decl, ref: Ref): Boolean {
    val from = ref.from?.let { decls[it] }
    val inside = from != null && (from.key == type.key || ancestors(from).any { it.key == type.key })
    return !inside && ref.kind != RefKind.IMPORT && !isTestRef(ref)
}

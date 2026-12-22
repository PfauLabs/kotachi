package io.pfaulabs.kotachi.rules

import io.pfaulabs.kotachi.semantic.Decl
import io.pfaulabs.kotachi.semantic.DeclKind
import io.pfaulabs.kotachi.semantic.EXT_PREFIX
import io.pfaulabs.kotachi.semantic.Ref
import io.pfaulabs.kotachi.semantic.RefKind

/** Generic calls that hold or pass values of their type argument and never look into its class. */
private val PLAIN_GENERIC_CALLS =
    Regex("""ext\|(kotlin(?!\.enum)|kotlinx\.coroutines|androidx\.compose\.runtime)\..*""")

private val STANDARD_CALLS = Regex("""ext\|(kotlin(?!\.enum)|java\.util)\..*""")

/** [ref] gives the class [decl] itself to code that may build its values or look into them. */
internal fun Program.handsOverType(decl: Decl, ref: Ref): Boolean = when (ref.kind) {
    RefKind.CALLABLE_REF -> !ref.namesLogger

    // A final class has no subclass, so here it is a type argument: `TypeToken<Page>`, `StateComponent<Settings>`.
    // The arguments of a project interface, as in `UseCase<Query, Page>`, stay in the program.
    RefKind.SUPERTYPE ->
        decl.modality == "final" &&
            ref.from?.let { decls[it] }?.takeIf { it.isType }?.supertypes.orEmpty().let { supertypes ->
                supertypes.isEmpty() || supertypes.any { it.startsWith(EXT_PREFIX) }
            }

    // `Page::class` in an argument, or `Page` in `decode<Page>()`; `Page.EMPTY` in an argument is a value.
    RefKind.READ -> "class-literal" in ref.flags && !ref.namesLogger

    RefKind.TYPE -> "type-argument" in ref.flags && ref.argOf?.let(::looksIntoTypes) == true

    RefKind.CALL,
    RefKind.WRITE,
    RefKind.IMPORT,
    RefKind.ANNOTATION,
    RefKind.DELEGATE,
    RefKind.OPERATOR,
    -> false
}

/**
 * The callee may create or read values of its type argument. A library's may; a project's only if it is `reified`
 * and hands the type on, unlike a typed lookup in a map (`values[key] as? T`).
 */
private fun Program.looksIntoTypes(callee: String): Boolean {
    val declared = decls[callee] ?: return !PLAIN_GENERIC_CALLS.matches(callee)
    val handsOn = outgoing[callee].orEmpty().any { (val kind, val to) ->
        kind == RefKind.CALL && !STANDARD_CALLS.matches(to)
    }

    return "reads-type-argument" in declared.flags || ("inline" in declared.flags && handsOn)
}

/** Annotated for a serializer, an ORM or a configuration binder, or with an annotation kotachi does not know. */
internal fun Program.isBoundData(decl: Decl): Boolean {
    val entities = models.boilerplate().entityAnnotations()
    val injected = models.boilerplate().fieldDiAnnotations()
    return hasRuntimeProjectAnnotation(decl) ||
        hasAnyAnnotation(decl, models.reflection().serializerTypeAnnotations()) ||
        hasAnyAnnotation(decl, entities, models.config().annotations()) ||
        customAnnotations(decl).isNotEmpty() ||
        childDecls(decl.key).any {
            it.kind == DeclKind.PROPERTY && hasFrameworkAnnotation(it) && !hasAnyAnnotation(it, injected)
        }
}

/** A function a framework calls for its result (`@GetMapping`); a DI provider's result stays in the program. */
internal fun Program.handsResultOver(decl: Decl): Boolean = decl.kind == DeclKind.FUN &&
    !isTest(decl) &&
    "returns-value" in decl.flags &&
    hasFrameworkAnnotation(decl) &&
    !hasAnyAnnotation(decl, models.boilerplate().beanAnnotations())
